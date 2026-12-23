package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A sender that gives up for good says so, and the receiver keeps nothing of the transfer. */
class SenderCancelTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var root: File

    @Before
    fun start() {
        root = File(System.getProperty("java.io.tmpdir"), "fileapex-sender-cancel-" + System.nanoTime()).also { it.mkdirs() }
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = root.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" }
            )
        }.also { it.start() }
    }

    @After
    fun stop() {
        peer.stop()
        root.deleteRecursively()
    }

    private fun query(txId: String, name: String = "big.bin") =
        "targetPath=" + URLEncoder.encode(File(root, name).absolutePath, "UTF-8") + "&from=self-test&txId=$txId"

    private fun post(path: String, body: ByteArray = ByteArray(0)): Int {
        val connection = peer.connection(path)
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        return connection.responseCode.also { connection.disconnect() }
    }

    private fun left() = root.walkTopDown().filter { it.isFile }.map { it.name }.toList()

    private fun segment(txId: String, offset: Int = 0) =
        post("/api/v1/files/upload-segment?${query(txId)}&totalSize=200000&offset=$offset&length=1000", ByteArray(1000) { 1 })

    @Test
    fun aCancelledSegmentedUploadLeavesNothingAndIsRefusedAfterwards() {
        assertEquals(200, segment("tx-cancel-seg"))
        assertTrue(left().isNotEmpty())
        assertEquals(200, post("/api/v1/files/upload-cancel?${query("tx-cancel-seg")}"))
        assertEquals(emptyList<String>(), left())
        assertEquals(410, segment("tx-cancel-seg", 1000))
        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun aCancelledSingleUploadLeavesNothing() {
        val code = post("/api/v1/files/upload?${query("tx-cancel-one")}&totalSize=5000&sha256=${"0".repeat(64)}", ByteArray(1000) { 1 })
        assertEquals(400, code)
        assertTrue(left().isNotEmpty())
        assertEquals(200, post("/api/v1/files/upload-cancel?${query("tx-cancel-one")}"))
        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun thePartIsFoundEvenWhenAnotherFileTookTheNameMeanwhile() {
        assertEquals(200, segment("tx-cancel-name"))
        File(root, "big.bin").writeText("someone else's")
        assertEquals(200, post("/api/v1/files/upload-cancel?${query("tx-cancel-name")}"))
        assertEquals(listOf("big.bin"), left())
    }

    @Test
    fun onlyTheNamedTransferIsRemoved() {
        assertEquals(200, segment("tx-keep-me"))
        val before = left()
        assertEquals(200, post("/api/v1/files/upload-cancel?${query("tx-other")}"))
        assertEquals(before, left())
        assertEquals(400, post("/api/v1/files/upload-cancel?${query("")}"))
        assertEquals(403, post("/api/v1/files/upload-cancel?targetPath=%2Fetc%2Fhosts&from=self-test&txId=tx-keep-me"))
        assertEquals(before, left())
    }

    @Test
    fun bytesStillArrivingWhenTheCancelLandsAreRemovedToo() {
        val connection = peer.connection("/api/v1/files/upload-segment?${query("tx-live")}&totalSize=200000&offset=0&length=100000")
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(100_000)
        val out = connection.outputStream
        out.write(ByteArray(40_000) { 1 })
        out.flush()
        waitUntil { left().isNotEmpty() }
        assertEquals(200, post("/api/v1/files/upload-cancel?${query("tx-live")}"))
        try {
            out.write(ByteArray(60_000) { 1 })
            out.close()
            assertEquals(410, connection.responseCode)
        } catch (_: IOException) {
            // The receiver may close first; what counts is what it kept.
        }
        connection.disconnect()
        waitUntil { left().isEmpty() }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            assertTrue("still there: ${left()}", System.nanoTime() < end)
            Thread.sleep(20)
        }
    }
}
