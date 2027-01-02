package com.fileapex.domain.transfer

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.di.newTestDatabase
import com.fileapex.domain.presence.LanScanBackoff
import com.fileapex.domain.presence.PeerPresenceMonitor
import com.fileapex.network.FileApexClient
import com.fileapex.util.NetworkUtils
import com.fileapex.platform.isActiveLanConnectivity
import com.fileapex.data.device.InMemoryDeviceDao
import com.fileapex.push.FileWaitingPush
import com.fileapex.push.PushAddress
import com.fileapex.push.PushResult
import com.fileapex.util.TestPorts
import com.fileapex.util.TimeUtils
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The real queue sending to an iPhone whose app is closed: its owner is told at once, not when the queue looks again a minute later. */
class TransferQueuePushTest {
    private val database = newTestDatabase()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository = DeviceRepository(InMemoryDeviceDao())
    private val client = FileApexClient(localDeviceId = { "mac" })
    private val presence = PeerPresenceMonitor(repository, client, LanScanBackoff(1_000L, 1_000L, TimeUtils::now))
    private val told = CopyOnWriteArrayList<PushAddress>()
    private val address = PushAddress("ab".repeat(32))
    private val file = File.createTempFile("queued", ".txt").apply { writeText("hello") }
    private val transfers = TransferManager(
        { repository }, client, FileTransferService(client = client), { true },
        { LocalIdentity(deviceId = "mac", deviceName = "Mac", rootPath = System.getProperty("java.io.tmpdir"), sharePort = 1) },
        { presence.onlineDeviceIds.value }, { presence }
    )
    private val queue = TransferQueueCoordinator(
        database.pendingTransferDao(), repository, transfers, presence, scope,
        FileWaitingPush({ if (it == "iphone") address else null }, { told += it; PushResult.Sent }, { _, _ -> }),
        com.fileapex.domain.share.StagedShareFiles(database)
    )

    @After fun stop() {
        scope.cancel()
        database.close()
        file.delete()
    }

    /** An address of this computer where nothing listens, like an iPhone whose app is closed. */
    private val lan = NetworkUtils.preferredLanIpv4().orEmpty()

    private fun send(lastSeen: Long, id: String = "iphone") = runBlocking {
        assumeTrue("needs a network", isActiveLanConnectivity())
        repository.upsert(PairedDeviceEntity(deviceId = id, deviceName = "Phone", lastKnownIp = lan, port = TestPorts.next(), publicKeyHash = "", rootPath = "/", os = "iOS", lastSeenEpochMs = lastSeen))
        queue.enqueueLocalPaths(listOf(file.absolutePath), listOf(id))
        withTimeout(20_000) {
            queue.pendingItems.first { items -> items.isNotEmpty() }
            while (database.pendingTransferDao().observeAll().first().single().let { it.lastAttemptEpochMs == 0L || it.status != "Queued" }) delay(50)
            if (id == "iphone") while (told.isEmpty()) delay(50) else delay(300)
        }
    }

    @Test fun aClosedIphoneIsToldWithTheFirstTry() {
        send(lastSeen = 0L)
        assertEquals(listOf(address), told)
    }

    /** It was closed a moment ago, so it still shows as online until the send fails. */
    @Test fun anIphoneThatStillLooksOnlineIsToldWhenTheSendFails() {
        send(lastSeen = TimeUtils.now())
        assertEquals(listOf(address), told)
    }

    @Test fun aQueuedFileIsInUseUntilItsRowIsGone() = runBlocking {
        repository.upsert(PairedDeviceEntity(deviceId = "honor", deviceName = "Phone", lastKnownIp = "", port = 1, publicKeyHash = "", rootPath = "/", os = "Android", lastSeenEpochMs = 0L))
        queue.enqueueLocalPaths(listOf(file.absolutePath), listOf("honor"))
        withTimeout(20_000) {
            assertEquals(setOf(file.absolutePath), queue.filesInUse.first())
            queue.remove(queue.pendingItems.first { it.isNotEmpty() }.single().id)
            assertEquals(emptySet<String>(), queue.filesInUse.first { it?.isEmpty() == true })
        }
    }

    @Test fun aRowThatCannotBeReadMeansAnyFileMayBeInUse() = runBlocking {
        val row = com.fileapex.data.db.PendingTransferEntity("bad", 1L, "Paused", "Sources", "{", "[]", "x")
        database.pendingTransferDao().upsert(row)
        assertEquals(null, queue.filesInUse.first())
    }

    @Test fun aDeviceWithoutAPushAddressIsLeftAlone() {
        send(lastSeen = 0L, id = "honor")
        assertEquals(emptyList<PushAddress>(), told)
    }

    /** iOS keeps the connection of a sleeping app open, so the Mac connects and then never hears anything. */
    private fun phoneAt(answers: () -> Boolean): ServerSocket {
        val phone = ServerSocket(0, 50, InetAddress.getByName(lan))
        thread(isDaemon = true) {
            while (!phone.isClosed) {
                val socket = runCatching { phone.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        val line = socket.getInputStream().bufferedReader().readLine().orEmpty()
                        if (answers()) {
                            val body = if ("/health" in line) "ok:iphone" else "{}"
                            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                            socket.close()
                        }
                    }
                }
            }
        }
        return phone
    }

    private fun queueFor(phone: ServerSocket, lastSeen: Long) = runBlocking {
        repository.upsert(PairedDeviceEntity(deviceId = "iphone", deviceName = "Phone", lastKnownIp = lan, port = phone.localPort, publicKeyHash = "", rootPath = "/", os = "iOS", lastSeenEpochMs = lastSeen))
        queue.enqueueLocalPaths(listOf(file.absolutePath), listOf("iphone"))
    }

    @Test fun aSleepingIphoneThatShowsOfflineIsToldBeforeAnythingIsTried() {
        assumeTrue("needs a network", isActiveLanConnectivity())
        phoneAt(answers = { false }).use { phone ->
            queueFor(phone, lastSeen = 0L)
            runBlocking { withTimeout(1_000) { while (told.isEmpty()) delay(20) } }
        }
    }

    @Test fun aSleepingIphoneThatLooksOnlineIsToldWithinSecondsAndTheFileKeepsWaiting() {
        assumeTrue("needs a network", isActiveLanConnectivity())
        phoneAt(answers = { false }).use { phone ->
            val seen = TimeUtils.now() - 60_000L
            queueFor(phone, seen)
            runBlocking {
                withTimeout(6_000) { while (told.isEmpty()) delay(20) }
                delay(500)
                val row = database.pendingTransferDao().observeAll().first().single()
                assertEquals("Queued", row.status)
                assertTrue("looks at it again only when the phone is back", row.lastAttemptEpochMs > 0L)
                assertEquals("dialing is not being seen", seen, repository.getDevice("iphone")!!.lastSeenEpochMs)
                assertFalse(presence.isDeviceOnline(repository.getDevice("iphone")!!))
            }
        }
    }

    private suspend fun waitUntilSent(phone: String, withinMs: Long) = withTimeout(withinMs) {
        while (database.pendingTransferDao().observeAll().first().single { phone in it.pendingDeviceIdsJson }.attemptCount == 0) delay(20)
    }

    @Test fun anOpenIphoneIsSentTheFile() {
        assumeTrue("needs a network", isActiveLanConnectivity())
        phoneAt(answers = { true }).use { phone ->
            queueFor(phone, TimeUtils.now())
            runBlocking { waitUntilSent("iphone", 5_000) }
        }
    }

    @Test fun anIphoneThatWakesUpIsSentTheFileRightAway() {
        assumeTrue("needs a network", isActiveLanConnectivity())
        var awake = false
        phoneAt(answers = { awake }).use { phone ->
            queue.ensureDrainWatcher()
            queueFor(phone, lastSeen = 0L)
            runBlocking {
                withTimeout(12_000) { while (database.pendingTransferDao().observeAll().first().single().lastAttemptEpochMs == 0L) delay(20) }
                awake = true
                presence.notifyPassiveReachability("iphone")
                waitUntilSent("iphone", 4_000)
            }
        }
    }

    @Test fun aFileRemovedWhileThePhoneIsAskedStaysRemovedAndIsNotAnnounced() {
        assumeTrue("needs a network", isActiveLanConnectivity())
        phoneAt(answers = { false }).use { phone ->
            queueFor(phone, TimeUtils.now())
            runBlocking {
                queue.remove(database.pendingTransferDao().observeAll().first().single().id)
                delay(6_000)
                assertEquals(0, database.pendingTransferDao().observeAll().first().size)
                assertEquals(emptyList<PushAddress>(), told)
            }
        }
    }
}
