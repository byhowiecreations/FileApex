package com.fileapex.domain.transfer

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.InMemoryDeviceDao
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.di.newTestDatabase
import com.fileapex.domain.presence.LanScanBackoff
import com.fileapex.domain.presence.PeerPresenceMonitor
import com.fileapex.domain.share.StagedShareFiles
import com.fileapex.network.FileApexClient
import com.fileapex.platform.isActiveLanConnectivity
import com.fileapex.push.FileWaitingPush
import com.fileapex.push.PushResult
import com.fileapex.security.tls.PeerTlsConnector
import com.fileapex.security.tls.PeerTlsRoutes
import com.fileapex.security.tls.TlsFrontServer
import com.fileapex.security.tls.TlsIdentityFactory
import com.fileapex.security.tls.TlsIdentityStore
import com.fileapex.security.tls.TlsPeerDirectory
import com.fileapex.util.NetworkUtils
import com.fileapex.util.TimeUtils
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The real queue against devices that take some files and refuse others: only what is missing stays queued, and only for who misses it. */
class PartlyDeliveredQueueRowTest {
    @get:Rule val tmp = TemporaryFolder()

    private val database = newTestDatabase()
    private val dao = database.pendingTransferDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository = DeviceRepository(InMemoryDeviceDao())
    private val client = FileApexClient(localDeviceId = { "mac" })
    private val presence = PeerPresenceMonitor(repository, client, LanScanBackoff(1_000L, 1_000L, TimeUtils::now))
    private val transfers = TransferManager(
        { repository }, client, FileTransferService(client = client), { true },
        { LocalIdentity(deviceId = "mac", deviceName = "Mac", rootPath = System.getProperty("java.io.tmpdir"), sharePort = 1) },
        { presence.onlineDeviceIds.value }, { presence }
    )
    private val queue = TransferQueueCoordinator(
        dao, repository, transfers, presence, scope,
        FileWaitingPush({ null }, { PushResult.Sent }, { _, _ -> }), StagedShareFiles(database)
    )
    private val lan = NetworkUtils.preferredLanIpv4().orEmpty()
    private val receivers = mutableListOf<Receiver>()
    private val ownKeys by lazy { TlsIdentityStore(tmp.newFolder("tls"), emptyList()) }
    private val onlyThisComputer = object : TlsPeerDirectory {
        override fun deviceIdForPin(pin: String) = if (pin == ownKeys.getOrCreate().pin) "mac" else null
    }

    /** A device on the LAN behind the pinned TLS front that answers like FileApex and refuses the names in [refuses]. */
    private inner class Receiver(val id: String, @Volatile var refuses: Set<String> = emptySet()) {
        val uploads = CopyOnWriteArrayList<String>()
        /** Drops off the network once this many files arrived. */
        @Volatile var leavesAfter = Int.MAX_VALUE
        val folders = CopyOnWriteArrayList<String>()
        val streams = CopyOnWriteArrayList<String>()
        private val server = HttpServer.create(InetSocketAddress(0), 0).apply {
            executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
            createContext("/") { answer(it) }
            start()
        }
        val port: Int get() = server.address.port
        private val identity = TlsIdentityFactory.generate()
        private val front = TlsFrontServer({ identity }, onlyThisComputer, lan, 0, port) { _, _ -> }
        private val route = PeerTlsRoutes.holdRoute(id, setOf(identity.pin), lan, port, front.start())

        private fun answer(call: HttpExchange) {
            if (uploads.size >= leavesAfter) {
                front.stop()
                call.close()
                return
            }
            call.requestBody.use { it.readBytes() }
            val query = call.requestURI.query.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val name = (query["targetPath"] ?: query["path"]).orEmpty().substringAfterLast('/')
            var status = 200
            val body = when (call.requestURI.path) {
                "/health" -> "ok:$id"
                "/api/v1/files/resume" -> """{"offset":0,"complete":false}"""
                "/api/v1/files/mkdir" -> "ok".also { folders += name }
                "/api/v1/files/stream" -> "".also { streams += name; status = 404 }
                "/api/v1/files/upload" -> "ok".also { if (name in refuses) status = 500 else uploads += name }
                else -> "{}"
            }.toByteArray()
            call.sendResponseHeaders(status, if (body.isEmpty()) -1L else body.size.toLong())
            call.responseBody.use { it.write(body) }
        }

        fun stop() {
            route.close()
            front.stop()
            server.stop(0)
        }
    }

    @Before fun needsANetwork() {
        assumeTrue("needs a network", isActiveLanConnectivity() && lan.isNotEmpty())
        TransferActivityGuard.reset()
        PeerTlsConnector.configure { ownKeys }
    }

    @After fun stop() {
        scope.cancel()
        receivers.forEach { it.stop() }
        database.close()
        TransferActivityGuard.reset()
    }

    private fun receiver(id: String, refuses: Set<String> = emptySet()) = Receiver(id, refuses).also { receiver ->
        receivers += receiver
        runBlocking {
            repository.upsert(PairedDeviceEntity(deviceId = id, deviceName = id, lastKnownIp = lan, port = receiver.port, publicKeyHash = "", rootPath = "/", os = "Android", lastSeenEpochMs = TimeUtils.now()))
        }
    }

    private fun local(name: String) = File(tmp.root, name).apply { writeText(name) }.let {
        MultiCopySource.Local(fileName = name, sizeBytes = it.length(), absolutePath = it.absolutePath)
    }

    private suspend fun rows(): List<PendingTransferEntity> = dao.observeAll().first()

    private suspend fun settled(withinMs: Long = 20_000): List<PendingTransferEntity> = withTimeout(withinMs) {
        while (rows().any { it.attemptCount == 0 || it.status == "Sending" }) delay(50)
        rows()
    }

    private fun names(row: PendingTransferEntity) = QueuedTransferSources.decodeSources(row) { }.orEmpty().map { it.fileName }.sorted()
    private fun devices(row: PendingTransferEntity) = QueuedTransferSources.decodeDeviceIds(row.pendingDeviceIdsJson)

    @Test fun aRefusedFileStaysQueuedWithTheReasonAndTheOthersDoNot() = runBlocking {
        val phone = receiver("phone", refuses = setOf("bad.txt"))
        queue.enqueueSources(listOf(local("a.txt"), local("bad.txt"), local("c.txt")), listOf("phone"))
        val row = settled().single()
        assertEquals(listOf("a.txt", "c.txt"), phone.uploads.sorted())
        assertEquals(listOf("bad.txt"), names(row))
        assertTrue("reason: ${row.lastError}", row.lastError.orEmpty().startsWith("bad.txt: "))
    }

    @Test fun filesQueuedByPathAreKeptTheSameWay() = runBlocking {
        receiver("phone", refuses = setOf("bad.txt"))
        queue.enqueueLocalPaths(listOf(local("a.txt").absolutePath, local("bad.txt").absolutePath), listOf("phone"))
        assertEquals(listOf("bad.txt"), names(settled().single()))
    }

    @Test fun eachDeviceKeepsOnlyWhatItMisses() = runBlocking {
        receiver("one", refuses = setOf("a.txt"))
        receiver("two", refuses = setOf("b.txt"))
        receiver("three")
        queue.enqueueSources(listOf(local("a.txt"), local("b.txt")), listOf("one", "two", "three"))
        val left = settled().associate { devices(it).single() to names(it) }
        assertEquals(mapOf("one" to listOf("a.txt"), "two" to listOf("b.txt")), left)
    }

    @Test fun aRetrySendsOnlyTheMissingFileAndThenTheRowIsGone() = runBlocking {
        val phone = receiver("phone", refuses = setOf("bad.txt"))
        queue.enqueueSources(listOf(local("a.txt"), local("bad.txt")), listOf("phone"))
        val row = settled().single()
        phone.refuses = emptySet()
        queue.retryNow(row.id)
        withTimeout(10_000) { while (rows().isNotEmpty()) delay(50) }
        assertEquals(listOf("a.txt", "bad.txt"), phone.uploads.sorted())
    }

    @Test fun aRefusedSendIsNotRepeatedAtOnce() = runBlocking {
        receiver("phone", refuses = setOf("bad.txt"))
        queue.ensureDrainWatcher()
        queue.enqueueSources(listOf(local("bad.txt")), listOf("phone"))
        settled()
        delay(4_000)
        val row = rows().single()
        assertEquals("Queued" to 1, row.status to row.attemptCount)
    }

    @Test fun aFolderQueuedFromAnotherDeviceArrivesAsAFolder() = runBlocking {
        val phone = receiver("phone")
        val source = receiver("source")
        queue.enqueueSources(listOf(MultiCopySource.Remote("Empty", 0L, "/x/Empty", lan, source.port, isDirectory = true)), listOf("phone"))
        withTimeout(20_000) { while (rows().any { it.attemptCount == 0 }) delay(50) }
        assertEquals(listOf("Empty"), phone.folders.toList())
        assertEquals(emptyList<String>(), source.streams.toList())
    }

    @Test fun aDeviceThatIsAwayKeepsEveryFileWithoutTheOtherDevicesError() = runBlocking {
        receiver("here", refuses = setOf("bad.txt"))
        val away = receiver("away")
        away.stop()
        queue.enqueueSources(listOf(local("a.txt"), local("bad.txt")), listOf("here", "away"))
        val left = settled().associateBy { devices(it).single() }
        assertEquals(listOf("bad.txt"), names(left.getValue("here")))
        assertEquals(listOf("a.txt", "bad.txt"), names(left.getValue("away")))
        assertFalse(left.getValue("away").lastError.orEmpty().contains("bad.txt: Upload failed"))
    }

    @Test fun aConnectionLostHalfWayKeepsTheFilesThatDidNotArrive() = runBlocking {
        val phone = receiver("phone")
        phone.leavesAfter = 2
        val all = (1..12).map { "f$it.txt" }
        queue.enqueueSources(all.map { local(it) }, listOf("phone"))
        val missing = settled().flatMap { names(it) }
        assertTrue("some arrived: ${phone.uploads}", phone.uploads.isNotEmpty())
        assertEquals("nothing is lost", all.sorted(), (phone.uploads + missing).distinct().sorted())
        assertTrue("the rest waits: $missing", missing.isNotEmpty())
    }

    @Test fun anUnreadableFolderStaysQueuedAndArrivesOnceItCanBeRead() = runBlocking {
        val phone = receiver("phone")
        val album = tmp.newFolder("Album")
        File(album, "a.txt").writeText("a")
        val locked = File(album, "locked").apply { mkdirs() }
        File(locked, "b.txt").writeText("b")
        locked.setReadable(false)
        assumeTrue("the account running this ignores folder permissions", locked.list() == null)
        try {
            queue.enqueueLocalPaths(listOf(album.absolutePath), listOf("phone"))
            val row = settled().single()
            assertEquals(listOf("locked"), names(row))
            locked.setReadable(true)
            queue.retryNow(row.id)
            withTimeout(10_000) { while (rows().isNotEmpty()) delay(50) }
            assertEquals(listOf("a.txt", "b.txt"), phone.uploads.sorted())
        } finally {
            locked.setReadable(true)
        }
    }
}
