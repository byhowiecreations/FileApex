package com.fileapex.security.tls

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.domain.clipboard.ClipboardCrypto
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Talks to a real Go daemon, which it starts itself through `TestInteropHold` (see native/tsnet/daemon/interop_test.go) on
 * 127.0.0.1:18080/18081. Runs in `desktopHybridTlsTest` because the daemon only accepts post-quantum handshakes, which need
 * JDK 27. Skipped only where Go is not installed. The peer keys are the fixed test vector.
 */
class GoDaemonInteropTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val aPriv = Base64.getDecoder().decode("AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA=")
    private val aPubB64 = "B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw="
    private val json = Json { ignoreUnknownKeys = true }
    private val me = "kotlin-peer"

    private interface Native_ : Library {
        fun fileapex_lan_tls_set_routes(json: String): Int
        fun fileapex_lan_tls_set_identity(p12: Pointer, p12Len: Int, password: String): Int
        fun fileapex_lan_http_execute(m: String, url: String, ct: String?, b: Pointer?, bl: Int, t: Int, s: IntByReference, ob: PointerByReference, ol: IntByReference): Int
        fun fileapex_lan_http_free(ptr: Pointer?)
    }

    private var daemon: Process? = null

    @Before
    fun startDaemon() {
        val go = System.getProperty("fileapex.test.go") ?: "go"
        assumeTrue("Go is not installed", runCatching { ProcessBuilder(go, "version").start().waitFor() == 0 }.getOrDefault(false))
        assertTrue("port 18080 is taken by another program", runCatching { Socket("127.0.0.1", 18080).close() }.isFailure)
        val log = temp.newFile("daemon.log")
        val process = ProcessBuilder(go, "test", "./daemon", "-run", "TestInteropHold", "-count=1")
            .directory(File("../native/tsnet")).redirectErrorStream(true).redirectOutput(log)
            .apply { environment() += mapOf("FA_INTEROP_PEER_ID" to me, "FA_INTEROP_PEER_PUB" to aPubB64, "FA_INTEROP_HOLD_SECONDS" to "120") }
            .start()
        daemon = process
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(180)
        while (runCatching { getText("http://127.0.0.1:18080/api/v1/identity") }.isFailure) {
            assertTrue("the Go daemon ended: ${log.readText()}", process.isAlive)
            assertTrue("the Go daemon did not answer: ${log.readText()}", System.nanoTime() < deadline)
            Thread.sleep(100)
        }
    }

    /** `go test` runs the daemon as a child, which would outlive it. */
    @After
    fun stopDaemon() {
        val process = daemon ?: return
        val all = process.descendants().toList() + process.toHandle()
        all.forEach { it.destroyForcibly() }
        all.forEach { it.onExit().get(10, TimeUnit.SECONDS) }
    }

    private fun getText(url: String): String = URI(url).toURL().openStream().readBytes().decodeToString()

    @Test
    fun announceThenUseTlsAgainstTheGoDaemon() {
        val identity = json.parseToJsonElement(getText("http://127.0.0.1:18080/api/v1/identity")).jsonObject
        val goId = identity["deviceId"]!!.jsonPrimitive.content
        val goPub = identity["publicKey"]!!.jsonPrimitive.content
        val goPinClaim = identity["tlsPin"]!!.jsonPrimitive.content
        assertEquals("docker", identity["clientVersion"]!!.jsonPrimitive.content)
        val bPub = Base64.getDecoder().decode(goPub)
        val salt = ClipboardCrypto.pairSalt(me, goId)

        val store = TlsIdentityStore(File(temp.root, "kotlin-peer"), emptyList())
        val mine = store.getOrCreate()
        PeerTlsConnector.configure { store }

        val payload = """{"pin":"${mine.pin}","tlsPort":5555,"issuedAtEpochMs":${System.currentTimeMillis()}}"""
        val ann = TlsPinAnnouncement(me, aPubB64, ClipboardCrypto.encrypt(payload.encodeToByteArray(), aPriv, bPub, salt))
        val conn = URI("http://127.0.0.1:18080/api/v1/tls/pin").toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(json.encodeToString(TlsPinAnnouncement.serializer(), ann).encodeToByteArray()) }
        assertEquals(200, conn.responseCode)
        val reply = json.decodeFromString(TlsPinAnnouncement.serializer(), conn.inputStream.readBytes().decodeToString())
        assertEquals(goPub, reply.senderPublicKey)
        val opened = ClipboardCrypto.decrypt(reply.ciphertext, aPriv, bPub, salt).decodeToString()
        assertTrue(opened.contains(goPinClaim))

        val plain = URI("http://127.0.0.1:18080/api/v1/files/capabilities?from=$me").toURL().openConnection() as HttpURLConnection
        assertEquals(401, plain.responseCode)
        assertEquals("authentication_required", plain.errorStream.readBytes().decodeToString().trim())
        assertEquals(200, (URI("http://127.0.0.1:18080/api/v1/identity?from=$me").toURL().openConnection() as HttpURLConnection).responseCode)

        PeerTlsRoutes.update(listOf(PairedDeviceEntity(
            deviceId = goId, deviceName = "Go", lastKnownIp = "127.0.0.1", port = 18080, publicKeyHash = "", rootPath = "/",
            tlsPin = goPinClaim, tlsPort = 18081)))
        PeerTlsConnector.connect(Socket(), "127.0.0.1", 18080, 5000).use { sock ->
            sock.soTimeout = 8000
            sock.getOutputStream().apply { write("GET /api/v1/files/capabilities?from=$me HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            val text = sock.getInputStream().readBytes().decodeToString()
            assertTrue(text.take(40), text.startsWith("HTTP/1.1 200"))
            assertTrue(text.contains("backupSync"))
        }

        val size = 64L * 1024 * 1024
        val chunk = ByteArray(256 * 1024) { (it % 251).toByte() }
        val sha256 = MessageDigest.getInstance("SHA-256").apply { repeat((size / chunk.size).toInt()) { update(chunk) } }
            .digest().joinToString("") { "%02x".format(it) }
        PeerTlsConnector.connect(Socket(), "127.0.0.1", 18080, 5000).use { sock ->
            sock.soTimeout = 60_000
            val out = sock.getOutputStream()
            out.write("POST /api/v1/files/upload?targetPath=interop.bin&totalSize=$size&from=$me&txId=t1&sha256=$sha256 HTTP/1.1\r\nHost: x\r\nContent-Type: application/octet-stream\r\nContent-Length: $size\r\nConnection: close\r\n\r\n".toByteArray())
            var sent = 0L
            while (sent < size) { out.write(chunk); sent += chunk.size }
            out.flush()
            val text = sock.getInputStream().readBytes().decodeToString()
            assertTrue(text.take(60), text.startsWith("HTTP/1.1 201") || text.startsWith("HTTP/1.1 200"))
        }

        val dylib = File("../macos/build/Tray/libFileApexTray.dylib").absoluteFile
        if (dylib.isFile && System.getProperty("os.name").contains("Mac")) {
            val lib = Native.load(dylib.absolutePath, Native_::class.java)
            val p12 = TlsPkcs12.export(mine, "pw".toCharArray())
            val mem = Memory(p12.size.toLong()).also { it.write(0, p12, 0, p12.size) }
            assertEquals(0, lib.fileapex_lan_tls_set_identity(mem, p12.size, "pw"))
            assertEquals(0, lib.fileapex_lan_tls_set_routes("""[{"host":"127.0.0.1","port":18080,"tlsPort":18081,"pins":["$goPinClaim"]}]"""))
            val st = IntByReference(); val bp = PointerByReference(); val bl = IntByReference()
            val rc = lib.fileapex_lan_http_execute("GET", "http://127.0.0.1:18080/api/v1/files/capabilities?from=$me", null, null, 0, 8000, st, bp, bl)
            assertEquals(0, rc)
            assertEquals(200, st.value)
            assertTrue(bp.value.getByteArray(0, bl.value).decodeToString().contains("backupSync"))
        }
    }
}
