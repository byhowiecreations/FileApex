package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.util.TestPorts
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A route that fails unexpectedly tells the caller nothing about why; the reason stays in this device's own log. */
class RouteErrorBodyTest {
    private val secretText = "boom while reading /Users/someone/Private/diary.txt key=abc123"

    private class Throwing(private val text: String) : LocalExtensionApi {
        override suspend fun devices(): List<LocalShareDevice> = throw IllegalStateException(text)
        override suspend fun send(paths: List<String>, deviceIds: List<String>): LocalShareResult = throw IllegalStateException(text)
        override suspend fun postBulletin(text: String, paths: List<String>): LocalShareResult = throw IllegalStateException(text)
    }

    private val logged = CopyOnWriteArrayList<Pair<String, Throwable?>>()
    private var server: FileApexServer? = null
    private var port = 0

    @Before
    fun start() {
        port = TestPorts.next()
        server = FileApexServer(
            port = port,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = System.getProperty("java.io.tmpdir"), sharePort = port) },
            localExtension = Throwing(secretText),
            onLog = { message, error -> logged += message to error }
        ).also { it.start() }
        repeat(50) { if (runCatching { ServerSocket(port).use { } }.isFailure) return@repeat; Thread.sleep(100) }
    }

    @After
    fun stop() {
        server?.stop()
    }

    private fun get(path: String): Pair<Int, String> {
        val c = URI("http://127.0.0.1:$port$path").toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 5000
        c.setRequestProperty(LocalApiToken.HEADER, LocalApiToken.current)
        return try {
            val code = c.responseCode
            code to (if (code in 200..299) c.inputStream else c.errorStream)?.readBytes()?.decodeToString().orEmpty()
        } finally {
            c.disconnect()
        }
    }

    @Test fun anUnexpectedFailureAnswersWithAFixedBodyThatCarriesNoExceptionText() {
        val (code, body) = get("/api/v1/local/devices")
        assertEquals(500, code)
        assertEquals("Internal server error", body)
        assertFalse(body.contains("Private") || body.contains("abc123") || body.contains("boom"))
    }

    @Test fun theCauseIsKeptInTheLocalLog() {
        get("/api/v1/local/devices")
        val entry = logged.firstOrNull { it.second?.message == secretText }
        assertTrue("the cause was not logged: $logged", entry != null)
    }

    private fun source(path: String): String =
        (File(path).takeIf { it.isFile } ?: File("shared/$path").takeIf { it.isFile } ?: File("../$path")).readText()

    @Test fun noServerCodeEchoesAnExceptionMessageBackToTheCaller() {
        val dir = File("src/commonMain/kotlin/com/fileapex/network").takeIf { it.isDirectory } ?: File("shared/src/commonMain/kotlin/com/fileapex/network")
        val files = dir.listFiles { f -> f.extension == "kt" }!!.toList() + File(dir, "routes").listFiles { f -> f.extension == "kt" }!!.toList()
        val offenders = files.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                val echoes = Regex("""\b(error|cause|e|it|failure)\.(message|localizedMessage)\s*\?:""").containsMatchIn(line)
                if (echoes && !line.contains("onLog")) "${file.name}:${index + 1}" else null
            }
        }
        assertEquals("exception text is sent to callers at: $offenders", emptyList<String>(), offenders)
    }
}
