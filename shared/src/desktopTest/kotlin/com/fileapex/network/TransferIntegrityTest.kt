package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.util.TestPorts
import java.io.File
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** No received or downloaded file reaches its final name unless its SHA-256 matches (FA-74 findings 1 to 4). */
class TransferIntegrityTest {
    private class Peer(val server: FileApexServer, val bridge: IrohStyleBridge, val port: Int, val root: File)

    private val peers = mutableListOf<Peer>()
    private lateinit var local: File
    private val client = FileApexClient(localDeviceId = { "self-test" })

    @Before
    fun setUp() {
        local = File(System.getProperty("java.io.tmpdir"), "fileapex-integrity-local-" + System.nanoTime()).also { it.mkdirs() }
    }

    @After
    fun tearDown() {
        peers.forEach { it.bridge.close(); it.server.stop(); it.root.deleteRecursively() }
        IrohBridgePorts.clear()
        local.deleteRecursively()
    }

    private val logged = java.util.concurrent.CopyOnWriteArrayList<String>()

    private fun startPeer(): Peer {
        val root = File(System.getProperty("java.io.tmpdir"), "fileapex-integrity-peer-" + System.nanoTime()).also { it.mkdirs() }
        val port = TestPorts.next()
        val bridgePort = TestPorts.next()
        val server = FileApexServer(
            isDeviceRevoked = { _, _ -> false },
            port = port,
            bridgePort = bridgePort,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Peer", rootPath = root.absolutePath, sharePort = port) },
            isRosterMember = { true },
            onLog = { message, _ -> logged += message }
        ).also { it.start() }
        Thread.sleep(500)
        val bridge = IrohStyleBridge(bridgePort, "self-test")
        IrohBridgePorts.add(bridge.port)
        return Peer(server, bridge, bridge.port, root).also { peers += it }
    }

    private fun payload(size: Int, salt: Int = 0): ByteArray = ByteArray(size) { (it * 31 + it / 7 + salt).toByte() }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun get(peer: Peer, pathAndQuery: String): Pair<Int, String> {
        val connection = URI("http://127.0.0.1:${peer.port}$pathAndQuery").toURL().openConnection() as java.net.HttpURLConnection
        return try {
            val code = connection.responseCode
            code to (if (code in 200..299) connection.inputStream else connection.errorStream)?.readBytes()?.decodeToString().orEmpty()
        } finally { connection.disconnect() }
    }

    @Test
    fun resumeProbeDropsAFullLengthPartWhoseBytesAreWrong() = runBlocking {
        val peer = startPeer()
        val data = payload(4_000)
        val remote = File(peer.root, "x.bin")
        val part = File(SocketFileStreamer.partPathFor(remote.absolutePath, "tx-1"))
        part.writeBytes(payload(4_000, salt = 1))

        val offset = client.uploads.queryUploadResumeOffset(
            "127.0.0.1", peer.port, remote.absolutePath, expectedSizeBytes = 4_000L, transactionId = "tx-1", sha256 = sha(data)
        )

        assertEquals(0L, offset)
        assertFalse(remote.exists())
        assertFalse(part.exists())
    }

    @Test
    fun resumeProbeFinalizesAFullLengthPartWhoseHashMatches() = runBlocking {
        val peer = startPeer()
        val data = payload(4_000)
        val remote = File(peer.root, "x.bin")
        File(SocketFileStreamer.partPathFor(remote.absolutePath, "tx-1")).writeBytes(data)

        val offset = client.uploads.queryUploadResumeOffset(
            "127.0.0.1", peer.port, remote.absolutePath, expectedSizeBytes = 4_000L, transactionId = "tx-1", sha256 = sha(data)
        )

        assertEquals(4_000L, offset)
        assertArrayEquals(data, remote.readBytes())
    }

    @Test
    fun resumeProbeWithoutAHashNeverFinalizes() = runBlocking {
        val peer = startPeer()
        val remote = File(peer.root, "x.bin")
        File(SocketFileStreamer.partPathFor(remote.absolutePath, "tx-1")).writeBytes(payload(4_000))

        val offset = client.uploads.queryUploadResumeOffset(
            "127.0.0.1", peer.port, remote.absolutePath, expectedSizeBytes = 4_000L, transactionId = "tx-1"
        )

        assertEquals(0L, offset)
        assertFalse(remote.exists())
    }

    @Test
    fun uploadsFromOlderSendersWithoutAHashAreRefused() {
        val peer = startPeer()
        val target = URLEncoder.encode(File(peer.root, "n.txt").absolutePath, "UTF-8")
        val connection = URI("http://127.0.0.1:${peer.port}/api/v1/files/upload?targetPath=$target&from=self-test&totalSize=3").toURL()
            .openConnection() as java.net.HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(3)
        connection.outputStream.use { it.write("abc".toByteArray()) }
        assertEquals(400, connection.responseCode)
        connection.disconnect()
        assertFalse(File(peer.root, "n.txt").exists())
    }

    @Test
    fun remoteListingsHideTransferScratchFiles() {
        val peer = startPeer()
        File(peer.root, "real.txt").writeText("x")
        File(peer.root, "real.txt.fileapex-part").writeText("x")
        File(peer.root, "big.bin.tx.fileapex-segpart").writeText("x")
        File(peer.root, "big.bin.fileapex-segpart").writeText("x")
        File(peer.root, "big.bin.fileapex-segpart.fileapex-ranges").writeText("x")
        File(peer.root, "other.fileapex-ranges").writeText("x")

        val (code, body) = get(peer, "/api/v1/files/list?path=" + URLEncoder.encode(peer.root.absolutePath, "UTF-8"))

        assertEquals(200, code)
        assertTrue(body.contains("real.txt\""))
        assertFalse(body.contains("-part"))
        assertFalse(body.contains("-segpart"))
        assertFalse(body.contains("-ranges"))
    }

    @Test
    fun theDigestRouteReportsTheFileHash() {
        val peer = startPeer()
        val data = payload(10_000)
        val file = File(peer.root, "d.bin").also { it.writeBytes(data) }

        val (code, body) = get(peer, "/api/v1/files/digest?path=" + URLEncoder.encode(file.absolutePath, "UTF-8"))

        assertEquals(200, code)
        assertEquals(sha(data), body.trim())
    }

    @Test
    fun aFullLengthPartWithWrongBytesIsNotKeptAsTheDownload() = runBlocking {
        val peer = startPeer()
        val data = payload(300_000)
        val source = File(peer.root, "a.bin").also { it.writeBytes(data) }
        val target = File(local, "a.bin")
        File(SocketFileStreamer.partPathFor(target.absolutePath)).writeBytes(payload(300_000, salt = 5))

        client.downloads.downloadToLocal(
            "127.0.0.1", peer.port, source.absolutePath, target.absolutePath, expectedSizeBytes = data.size.toLong()
        )

        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun relayCarriesTheSourceHashSoTheReceiverCanCheckIt() = runBlocking {
        val source = startPeer()
        val dest = startPeer()
        val data = payload(200_000)
        File(source.root, "x.bin").writeBytes(data)
        val remote = File(dest.root, "x.bin")

        client.relays.relayRemoteFile(
            "127.0.0.1", source.port, File(source.root, "x.bin").absolutePath, data.size.toLong(),
            "127.0.0.1", dest.port, remote.absolutePath,
            transactionId = "tx-relay", transactionTimestampEpochMs = System.currentTimeMillis()
        )

        assertArrayEquals(data, remote.readBytes())
    }

    @Test
    fun transferLogsNameTheFileButNeverItsFolder() = runBlocking {
        val peer = startPeer()
        val data = payload(4_000)
        val source = File(local, "log-me.bin").also { it.writeBytes(data) }
        val remote = File(peer.root, "log-me.bin")

        client.uploads.uploadFromLocal("127.0.0.1", peer.port, source.absolutePath, remote.absolutePath, transactionId = "tx-log")

        assertTrue(logged.any { it.contains("log-me.bin") })
        assertTrue(logged.none { it.contains(peer.root.absolutePath) || it.contains(peer.root.parent) })
    }
}
