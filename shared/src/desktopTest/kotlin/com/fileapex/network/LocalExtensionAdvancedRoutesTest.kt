package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.util.TestPorts
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifies the local loopback API endpoints added for macOS Shortcuts (clipboard) and WidgetKit (recent bulletin).
 */
class LocalExtensionAdvancedRoutesTest {
    private class Fake : LocalExtensionApi {
        val clipboardTargets = mutableListOf<String>()
        var lastBulletinLimit = -1

        override suspend fun devices() = listOf(LocalShareDevice("d1", "Fold", true))
        override suspend fun send(paths: List<String>, deviceIds: List<String>) = LocalShareResult(true, "ok")
        override suspend fun postBulletin(text: String, paths: List<String>) = LocalShareResult(true, "ok")

        override suspend fun sendClipboard(deviceId: String): LocalShareResult {
            clipboardTargets += deviceId
            return LocalShareResult(true, "Clipboard sent")
        }

        override suspend fun recentBulletin(limit: Int): List<LocalBulletinItem> {
            lastBulletinLimit = limit
            return listOf(LocalBulletinItem("m1", "Hello from Mac", "MacBook", 1700000000000L, null))
        }
    }

    private var server: FileApexServer? = null
    private var port = 0
    private val fake = Fake()

    @Before
    fun start() {
        port = TestPorts.next()
        server = FileApexServer(
            port = port,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = System.getProperty("java.io.tmpdir"), sharePort = port) },
            localExtension = fake
        ).also { it.start() }
        repeat(50) { if (runCatching { ServerSocket(port).use { } }.isFailure) return@repeat; Thread.sleep(100) }
    }

    @After
    fun stop() {
        server?.stop()
    }

    private fun call(method: String, path: String, body: String? = null, token: String? = LocalApiToken.current): Pair<Int, String> {
        val c = URI("http://127.0.0.1:$port$path").toURL().openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 3000; c.readTimeout = 5000
        if (token != null) c.setRequestProperty(LocalApiToken.HEADER, token)
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        return try {
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.readBytes()?.decodeToString().orEmpty()
            code to text
        } finally {
            c.disconnect()
        }
    }

    @Test
    fun allNewLocalEndpointsRequireToken() {
        assertEquals(401, call("POST", "/api/v1/local/clipboard", """{"deviceId":"d1"}""", token = null).first)
        assertEquals(401, call("GET", "/api/v1/local/bulletin/recent", token = null).first)
    }

    @Test
    fun sendClipboardValidatesAndForwardsDeviceId() {
        assertEquals(400, call("POST", "/api/v1/local/clipboard", """{"deviceId":""}""").first)
        val (code, body) = call("POST", "/api/v1/local/clipboard", """{"deviceId":"d1"}""")
        assertEquals(200, code)
        assertTrue(body.contains("\"ok\":true"))
        assertEquals(listOf("d1"), fake.clipboardTargets)
    }

    @Test
    fun recentBulletinClampsLimitAndReturnsItems() {
        val (code, body) = call("GET", "/api/v1/local/bulletin/recent?limit=999")
        assertEquals(200, code)
        assertEquals(50, fake.lastBulletinLimit)
        assertTrue(body.contains("Hello from Mac") && body.contains("MacBook"))
    }

    @Test
    fun noLocalEndpointReadsAnotherDevicesFiles() {
        assertEquals(404, call("GET", "/api/v1/local/peer/d1/files?path=/Docs").first)
        assertEquals(404, call("GET", "/api/v1/local/peer/d1/file?path=/Docs/readme.txt").first)
    }
}
