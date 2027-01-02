package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.storableEntryName
import com.fileapex.util.TestPorts
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReceivedFileSafetyTest {
    private class Peer(val server: FileApexServer, val bridge: IrohStyleBridge, val port: Int, val root: File)

    private val peers = mutableListOf<Peer>()
    private lateinit var local: File
    private val client = FileApexClient(localDeviceId = { "self-test" })

    @Before
    fun setUp() {
        local = File(System.getProperty("java.io.tmpdir"), "fileapex-safety-local-" + System.nanoTime()).also { it.mkdirs() }
    }

    @After
    fun tearDown() {
        peers.forEach { it.bridge.close(); it.server.stop(); it.root.deleteRecursively() }
        IrohBridgePorts.clear()
        local.deleteRecursively()
    }

    private fun startPeer(): Peer {
        val root = File(System.getProperty("java.io.tmpdir"), "fileapex-safety-peer-" + System.nanoTime()).also { it.mkdirs() }
        val port = TestPorts.next()
        val bridgePort = TestPorts.next()
        val server = FileApexServer(
            isDeviceRevoked = { _, _ -> false },
            port = port,
            bridgePort = bridgePort,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Peer", rootPath = root.absolutePath, sharePort = port) },
            isRosterMember = { true }
        ).also { it.start() }
        Thread.sleep(500)
        val bridge = IrohStyleBridge(bridgePort, "self-test")
        IrohBridgePorts.add(bridge.port)
        return Peer(server, bridge, bridge.port, root).also { peers += it }
    }

    @Test
    fun downloadingTwoCaseOnlyCollidingFilesSideBySideDeliversBothComplete() = runBlocking {
        val peer = startPeer()
        val dirA = File(peer.root, "a").apply { mkdirs() }
        val dirB = File(peer.root, "b").apply { mkdirs() }
        val upperBytes = ByteArray(128 * 1024) { (it * 17 + 1).toByte() }
        val lowerBytes = ByteArray(128 * 1024) { (it * 29 + 5).toByte() }
        val upperFile = File(dirA, "IMG_1.JPG").apply { writeBytes(upperBytes) }
        val lowerFile = File(dirB, "img_1.jpg").apply { writeBytes(lowerBytes) }

        val items = listOf(
            RemoteFileItem("IMG_1.JPG", upperFile.absolutePath, upperBytes.size.toLong(), 0L, false, "image/jpeg"),
            RemoteFileItem("img_1.jpg", lowerFile.absolutePath, lowerBytes.size.toLong(), 0L, false, "image/jpeg")
        )

        val saved = FileTransferService(client = client).downloadRemoteToDownloads(
            "127.0.0.1", peer.port, items, destinationDirectory = local.absolutePath
        )

        assertEquals(2, saved.size)
        assertTrue(saved[0] != saved[1])
        val landedContents = saved.map { File(it).readBytes().toList() }.toSet()
        assertEquals(setOf(upperBytes.toList(), lowerBytes.toList()), landedContents)
        assertTrue(local.listFiles().orEmpty().none { SocketFileStreamer.isTransferScratchFile(it.name) })
    }

    @Test
    fun resumeAndCancelFindFileUnderItsSanitizedName() {
        val dir = File(local, "win-sim").apply { mkdirs() }
        val safeName = storableEntryName("Meeting 10:30.pdf", windowsRules = true)
        assertEquals("Meeting 10_30.pdf", safeName)
        val target = File(dir, safeName)
        val txId = "tx-resume-safe-name-1"
        val fullData = ByteArray(8192) { (it * 13).toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(fullData).joinToString("") { "%02x".format(it) }

        // Write half to the sanitized part path and verify resume finds it.
        val partPath = SocketFileStreamer.partPathFor(target.absolutePath, txId)
        File(partPath).writeBytes(fullData.copyOf(4096))
        val midState = TransferResumeProtocol.inspectIncoming(
            preferredPath = target.absolutePath,
            expectedSize = fullData.size.toLong(),
            transactionId = txId,
            senderDeviceId = "peer-1",
            expectedSha256 = sha
        )
        assertFalse(midState.complete)
        assertEquals(4096L, midState.offset)

        // Cancel removes the sanitized part file.
        SocketFileStreamer.discardTransfer(dir.absolutePath, txId)
        assertFalse(File(partPath).exists())

        // Re-upload whole file and verify inspectIncoming completes and stores it under safeName.
        val txId2 = "tx-resume-safe-name-2"
        val partPath2 = SocketFileStreamer.partPathFor(target.absolutePath, txId2)
        File(partPath2).writeBytes(fullData)
        val doneState = TransferResumeProtocol.inspectIncoming(
            preferredPath = target.absolutePath,
            expectedSize = fullData.size.toLong(),
            transactionId = txId2,
            senderDeviceId = "peer-1",
            expectedSha256 = sha
        )
        assertTrue(doneState.complete)
        assertTrue(target.isFile)
        assertArrayEquals(fullData, target.readBytes())
        assertFalse(File(partPath2).exists())
    }
}
