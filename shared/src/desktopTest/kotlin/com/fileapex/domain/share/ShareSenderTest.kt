package com.fileapex.domain.share

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.network.FileApexServer
import com.fileapex.network.IrohStyleBridge
import com.fileapex.util.TestPorts
import java.io.File
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What the share sheet does: send the staged files to one paired device named in the snapshot, with no app state around it. */
class ShareSenderTest {
    private lateinit var peerRoot: File
    private lateinit var local: File
    private lateinit var server: FileApexServer
    private lateinit var bridge: IrohStyleBridge

    @Before
    fun setUp() {
        peerRoot = File(System.getProperty("java.io.tmpdir"), "fileapex-share-peer-" + System.nanoTime()).also { it.mkdirs() }
        local = File(System.getProperty("java.io.tmpdir"), "fileapex-share-local-" + System.nanoTime()).also { it.mkdirs() }
        val port = TestPorts.next()
        val bridgePort = TestPorts.next()
        server = FileApexServer(
            isDeviceRevoked = { _, _ -> false },
            port = port,
            bridgePort = bridgePort,
            identityProvider = { LocalIdentity(deviceId = "peer-1", deviceName = "Peer", rootPath = peerRoot.absolutePath, sharePort = port) },
            isRosterMember = { true },
            receiveFolder = { peerRoot.absolutePath }
        ).also { it.start() }
        Thread.sleep(500)
        bridge = IrohStyleBridge(bridgePort, "fx-me")
        IrohBridgePorts.add(bridge.port)
    }

    @After
    fun tearDown() {
        bridge.close()
        server.stop()
        IrohBridgePorts.clear()
        peerRoot.deleteRecursively()
        local.deleteRecursively()
    }

    private fun staged(name: String, size: Int): String =
        File(local, name).also { it.writeBytes(ByteArray(size) { i -> (i * 31 + i / 7).toByte() }) }.absolutePath

    private fun snapshot() = ShareSnapshot("fx-me", listOf(SharePeer("peer-1", "Peer", "Android", "127.0.0.1", bridge.port, 0, "", "")))

    private fun received() = peerRoot.listFiles().orEmpty().filter { it.isFile }.map { it.name }.sorted()

    @Test
    fun filesReachTheChosenDevice() = runBlocking {
        val outcome = ShareSender.send(snapshot(), "peer-1", listOf(staged("a.jpg", 300_000), staged("b.jpg", 1_000)))
        assertNull(outcome.failure)
        assertEquals(2, outcome.sent)
        assertEquals(listOf("a.jpg", "b.jpg"), received())
        assertEquals(300_000L, File(peerRoot, "a.jpg").length())
    }

    @Test
    fun twoFilesWithTheSameNameBothArrive() = runBlocking {
        val first = File(local, "one").also { it.mkdirs() }.resolve("IMG_1.jpg").also { it.writeBytes(ByteArray(10) { 1 }) }
        val second = File(local, "two").also { it.mkdirs() }.resolve("IMG_1.jpg").also { it.writeBytes(ByteArray(20) { 2 }) }
        val outcome = ShareSender.send(snapshot(), "peer-1", listOf(first.absolutePath, second.absolutePath))
        assertNull(outcome.failure)
        assertEquals(listOf("IMG_1 (1).jpg", "IMG_1.jpg"), received())
    }

    @Test
    fun aLargeFileArrivesWhole() = runBlocking {
        val path = staged("big.bin", 12 * 1024 * 1024)
        val outcome = ShareSender.send(snapshot(), "peer-1", listOf(path))
        assertNull(outcome.failure)
        assertTrue(File(path).readBytes().contentEquals(File(peerRoot, "big.bin").readBytes()))
    }

    @Test
    fun anArrivingFileClearsWhatAnOlderSenderLeftBehind() = runBlocking {
        val stale = listOf("big.bin.old.fileapex-segpart", "big.bin.old.fileapex-segpart.fileapex-ranges").map { File(peerRoot, it) }
        stale.forEach { it.writeText("x"); it.setLastModified(System.currentTimeMillis() - 48 * 3_600_000L) }
        val recent = File(peerRoot, "other.bin.new.fileapex-segpart").also { it.writeText("x") }
        assertNull(ShareSender.send(snapshot(), "peer-1", listOf(staged("big.bin", 12 * 1024 * 1024))).failure)
        assertEquals(listOf("big.bin", recent.name), received())
    }

    @Test
    fun aDeviceMissingFromTheSnapshotFailsWithAMessageAndSendsNothing() = runBlocking {
        val outcome = ShareSender.send(snapshot(), "fx-unknown", listOf(staged("a.jpg", 10)))
        assertNotNull(outcome.failure)
        assertEquals(0, outcome.sent)
        assertEquals(emptyList<String>(), received())
    }

    @Test
    fun aMissingFileFailsWithoutSendingTheRest() = runBlocking {
        val outcome = ShareSender.send(snapshot(), "peer-1", listOf(File(local, "gone.jpg").absolutePath))
        assertNotNull(outcome.failure)
        assertEquals(0, outcome.sent)
    }

    @Test
    fun anUnreachablePeerReportsAFailureInsteadOfHanging() = runBlocking {
        val dead = ShareSnapshot("fx-me", listOf(SharePeer("peer-1", "Peer", "Android", "127.0.0.1", TestPorts.next(), 0, "", "")))
        val outcome = ShareSender.send(dead, "peer-1", listOf(staged("a.jpg", 10)))
        assertNotNull(outcome.failure)
        assertEquals(0, outcome.sent)
    }

    @Test
    fun progressIsReportedUpToTheTotal() = runBlocking {
        val seen = mutableListOf<Pair<Long, Long>>()
        val outcome = ShareSender.send(snapshot(), "peer-1", listOf(staged("a.bin", 3 * 1024 * 1024))) { done, total -> seen += done to total }
        assertNull(outcome.failure)
        assertTrue(seen.isNotEmpty())
        // The receiving server shares this process in the test, so its inbound stream is counted too.
        assertTrue(seen.last().second >= 3L * 1024 * 1024)
        assertEquals(seen.last().second, seen.last().first)
    }

    private fun peerAt(host: String, port: Int, pin: String = "aa") = SharePeer("peer-1", "Peer", "Android", host, port, 8443, pin, "")

    @Test
    fun aDeviceThatMovedIsReachedAtItsNewAddress() = runBlocking {
        val stale = peerAt("127.0.0.1", TestPorts.next())
        val outcome = ShareSender.sendTo(listOf(stale, snapshot().peers.single()), "fx-me", listOf(staged("a.jpg", 5_000), staged("b.jpg", 10)))
        assertNull(outcome.failure)
        assertEquals(2, outcome.sent)
        assertEquals(listOf("a.jpg", "b.jpg"), received())
    }

    @Test
    fun theAddressSeenOnTheNetworkNowIsTriedBeforeTheSavedOne() {
        val saved = peerAt("192.168.1.20", 8080)
        assertEquals(listOf("192.168.1.77", "192.168.1.20"), ShareSender.addressesOf(saved, listOf("192.168.1.77", "192.168.1.20", "192.168.1.77")).map { it.host })
        assertEquals(listOf(saved), ShareSender.addressesOf(saved, emptyList()))
    }

    @Test
    fun anAnnouncedAddressIsNeverUsedForADeviceWithoutAPinnedKey() {
        val unpinned = peerAt("192.168.1.20", 8080, pin = "")
        assertEquals(listOf(unpinned), ShareSender.addressesOf(unpinned, listOf("192.168.1.77")))
    }

    @Test
    fun aCancelledSendLeavesNothingOnTheReceiver() = runBlocking {
        val path = File(local, "huge.bin").also { java.io.RandomAccessFile(it, "rw").use { f -> f.setLength(600L * 1024 * 1024) } }.absolutePath
        val job = launch(kotlinx.coroutines.Dispatchers.Default) { ShareSender.send(snapshot(), "peer-1", listOf(path)) }
        kotlinx.coroutines.withTimeout(30_000) { while (peerRoot.listFiles().orEmpty().isEmpty()) kotlinx.coroutines.delay(5) }
        assertTrue("the cancel has to land while the file is still arriving", received().none { it == "huge.bin" })
        job.cancelAndJoin()
        kotlinx.coroutines.withTimeout(10_000) { while (peerRoot.listFiles().orEmpty().isNotEmpty()) kotlinx.coroutines.delay(20) }
    }
}
