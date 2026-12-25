package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What a receiver does with repeated, overlapping and hostile upload requests, over the real server. */
class ServerUploadRulesTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var root: File

    @Before
    fun start() {
        root = File(System.getProperty("java.io.tmpdir"), "fileapex-upload-rules-" + System.nanoTime()).also { it.mkdirs() }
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

    private val tx = "tx-" + System.nanoTime()
    private fun bytes(size: Int, seed: Int = 7) = ByteArray(size) { ((it * seed) % 251).toByte() }
    private fun sha256(body: ByteArray) = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
    private fun left() = root.walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList()
    private fun query(target: String, extra: String) = "targetPath=" + URLEncoder.encode(target, "UTF-8") + "&from=self-test$extra"
    private fun inRoot(name: String) = File(root, name).absolutePath

    private fun open(path: String, length: Int): HttpURLConnection = peer.connection(path).apply {
        requestMethod = "POST"
        doOutput = true
        connectTimeout = 5_000
        readTimeout = 20_000
        setFixedLengthStreamingMode(length)
    }

    private fun answer(connection: HttpURLConnection): Pair<Int, String> = try {
        val code = connection.responseCode
        code to (if (code in 200..299) connection.inputStream else connection.errorStream)?.readBytes()?.decodeToString().orEmpty()
    } finally {
        connection.disconnect()
    }

    private fun post(path: String, body: ByteArray = ByteArray(0)): Pair<Int, String> {
        val connection = open(path, body.size)
        connection.outputStream.use { it.write(body) }
        return answer(connection)
    }

    private fun upload(name: String, body: ByteArray, txId: String, offset: Int = 0, extra: String = "") = post(
        "/api/v1/files/upload?" + query(inRoot(name), "&totalSize=${body.size}&txId=$txId&offset=$offset&sha256=${sha256(body)}$extra"),
        body.copyOfRange(offset, body.size)
    )

    private fun get(path: String): Pair<Int, String> = answer(peer.connection(path).apply { connectTimeout = 5_000; readTimeout = 20_000 })

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            assertTrue("still there: ${left()}", System.nanoTime() < end)
            Thread.sleep(20)
        }
    }

    @Test
    fun aRepeatedUploadOfAStoredTransferIsAcceptedWithoutASecondCopy() {
        val body = bytes(5_000)
        assertEquals(201, upload("a.bin", body, tx).first)
        assertEquals(201, upload("a.bin", body, tx).first)
        assertEquals(listOf("a.bin"), left())
    }

    /** One id with another size is another file: answering "stored" would lose it. */
    @Test
    fun theSameIdWithAnotherSizeIsStoredAsItsOwnFile() {
        assertEquals(201, upload("a.bin", bytes(5_000), tx).first)
        assertEquals(201, upload("b.bin", bytes(6_000), tx).first)
        assertEquals(listOf("a.bin", "b.bin"), left())
    }

    /** The sender's network changed: its first request is still open here when the retry arrives. */
    @Test
    fun aRetryTakesOverFromARequestThatStalled() {
        val body = bytes(100_000)
        val stalled = open("/api/v1/files/upload?" + query(inRoot("a.bin"), "&totalSize=${body.size}&txId=$tx&sha256=${sha256(body)}"), body.size)
        val out = stalled.outputStream
        out.write(body, 0, 40_000)
        out.flush()
        waitUntil { root.listFiles().orEmpty().any { it.length() > 0L } }
        val (code, _) = upload("a.bin", body, tx)
        assertEquals(201, code)
        assertTrue(body.contentEquals(File(root, "a.bin").readBytes()))
        val first = try {
            out.write(body, 40_000, 60_000)
            out.close()
            answer(stalled).first
        } catch (_: IOException) {
            409
        }
        assertEquals("the request that lost its turn must not report success or a broken server", 409, first)
        assertEquals(listOf("a.bin"), left())
    }

    @Test
    fun askingWhereToResumeStopsTheStalledRequestAndTheRestCompletesTheFile() {
        val body = bytes(100_000)
        val stalled = open("/api/v1/files/upload?" + query(inRoot("a.bin"), "&totalSize=${body.size}&txId=$tx&sha256=${sha256(body)}"), body.size)
        val out = stalled.outputStream
        out.write(body, 0, 40_000)
        out.flush()
        waitUntil { root.listFiles().orEmpty().any { it.length() > 0L } }
        val (code, state) = get("/api/v1/files/resume?" + query(inRoot("a.bin"), "&expectedSize=${body.size}&txId=$tx&sha256=${sha256(body)}"))
        assertEquals(200, code)
        val offset = Regex("\"offset\":(\\d+)").find(state)?.groupValues?.get(1)?.toInt() ?: 0
        assertTrue("some bytes had arrived: $state", offset in 1..40_000)
        assertEquals(201, upload("a.bin", body, tx, offset).first)
        assertTrue(body.contentEquals(File(root, "a.bin").readBytes()))
        stalled.disconnect()
        waitUntil { left() == listOf("a.bin") }
    }

    @Test
    fun simultaneousRequestsForOneTransferLeaveOneWholeFile() {
        val body = bytes(400_000)
        val go = CountDownLatch(1)
        val codes = (1..6).map {
            CompletableFuture.supplyAsync {
                go.await(5, TimeUnit.SECONDS)
                try { upload("a.bin", body, tx).first } catch (_: IOException) { 409 }
            }
        }.also { go.countDown() }.map { it.get(30, TimeUnit.SECONDS) }
        assertTrue("$codes", codes.all { it == 201 || it == 409 })
        assertTrue("$codes", 201 in codes)
        assertEquals(listOf("a.bin"), left())
        assertTrue(body.contentEquals(File(root, "a.bin").readBytes()))
    }

    /** Without an id both share one part file, so they take turns instead of writing into each other. */
    @Test
    fun twoFilesOfOneNameWithoutAnIdAreBothStoredWhole() {
        val one = bytes(400_000, 3)
        val two = bytes(400_000, 5)
        val codes = listOf(one, two).map { body -> CompletableFuture.supplyAsync { upload("a.bin", body, "").first } }.map { it.get(30, TimeUnit.SECONDS) }
        assertEquals(listOf(201, 201), codes)
        assertEquals(listOf("a (1).bin", "a.bin"), left())
        assertEquals(setOf(sha256(one), sha256(two)), root.listFiles()!!.map { sha256(it.readBytes()) }.toSet())
    }

    @Test
    fun simultaneousCompletionsOfASegmentedUploadStoreOneFile() {
        val body = bytes(200_000)
        val common = "&totalSize=${body.size}&txId=$tx"
        assertEquals(200, post("/api/v1/files/upload-segment?" + query(inRoot("a.bin"), "$common&offset=0&length=${body.size}"), body).first)
        val codes = (1..4).map {
            CompletableFuture.supplyAsync { post("/api/v1/files/upload-complete?" + query(inRoot("a.bin"), "$common&sha256=${sha256(body)}")).first }
        }.map { it.get(30, TimeUnit.SECONDS) }
        assertEquals(listOf(201, 201, 201, 201), codes)
        assertEquals(listOf("a.bin"), left())
    }

    @Test
    fun anOffsetBeyondWhatArrivedIsRefused() {
        val (code, reason) = upload("a.bin", bytes(5_000), tx, offset = 1_000)
        assertEquals(400, code)
        assertEquals("resume_offset_invalid", reason)
        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun aBackupReplacesTheEarlierCopy() {
        assertEquals(201, upload("a.bin", bytes(5_000, 3), "$tx-1", extra = "&backup=1").first)
        val changed = bytes(6_000, 5)
        assertEquals(201, upload("a.bin", changed, "$tx-2", extra = "&backup=1").first)
        assertEquals(listOf("a.bin"), left())
        assertTrue(changed.contentEquals(File(root, "a.bin").readBytes()))
    }

    @Test
    fun everyUploadRouteRefusesAPathOutsideTheSharedFolder() {
        val outside = File(root.parentFile, root.name + "-outside.bin")
        val body = bytes(10)
        val common = "&totalSize=10&txId=$tx&sha256=${sha256(body)}&offset=0&length=10"
        for (route in listOf("upload", "upload-segment", "upload-complete")) {
            for ((target, expected) in listOf(
                outside.absolutePath to setOf(403),
                inRoot("../" + outside.name) to setOf(400, 403),
                "@inbox/../../" + outside.name to setOf(400, 403)
            )) {
                val code = try { post("/api/v1/files/$route?" + query(target, common), body).first } catch (_: IOException) { 403 }
                assertTrue("$route gave $code", code in expected)
            }
        }
        assertEquals(false, outside.exists())
        assertEquals(emptyList<String>(), left())
    }
}
