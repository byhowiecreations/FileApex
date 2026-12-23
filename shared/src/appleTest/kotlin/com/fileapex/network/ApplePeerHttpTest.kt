package com.fileapex.network

import com.fileapex.io.File
import com.fileapex.io.createTempFile
import com.fileapex.io.deleteIfExists
import com.fileapex.io.path
import com.fileapex.io.writeBytes
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApplePeerHttpTest {
    private val big = ByteArray(1_500_000) { (it * 7).toByte() }

    private fun server(): EmbeddedServer<*, *> = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
        routing {
            get("/api/v1/health/hello") { call.respondText("hello  ") }
            get("/api/v1/health/headers") { call.response.header("X-Probe", "yes"); call.respondText("ok") }
            get("/api/v1/health/status") { call.respondText("nope", status = io.ktor.http.HttpStatusCode.Forbidden) }
            post("/api/v1/health/echo") { call.respondText(call.receiveText() + "|" + call.request.headers["Content-Type"]) }
            get("/api/v1/health/big") {
                val range = call.request.headers["Range"]
                val from = range?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
                call.respondBytesWriter { writeFully(big, from, big.size) }
            }
            post("/api/v1/health/upload") {
                val channel = call.receiveChannel()
                var total = 0L
                var sum = 0
                val buffer = ByteArray(32_768)
                while (true) {
                    val read = channel.readAvailable(buffer)
                    if (read < 0) break
                    for (i in 0 until read) sum = sum * 31 + buffer[i]
                    total += read
                }
                call.respondText("$total:$sum")
            }
        }
    }

    private fun checksum(bytes: ByteArray, from: Int = 0, to: Int = bytes.size): Int {
        var sum = 0
        for (i in from until to) sum = sum * 31 + bytes[i]
        return sum
    }

    private fun <T> withServer(block: suspend (Int) -> T): T = runBlocking {
        val server = server()
        server.start(wait = false)
        try {
            block(server.engine.resolvedConnectors().first().port)
        } finally {
            server.stop(100, 500)
        }
    }

    @Test fun getAndPostReturnStatusTrimmedBodyAndLowercaseHeaders() = withServer<Unit> { port ->
        val get = assertNotNull(peerHttpGet("127.0.0.1", port, "/api/v1/health/hello", 5000))
        assertEquals(200, get.statusCode)
        assertEquals("hello", get.body)
        assertEquals("yes", assertNotNull(peerHttpGet("127.0.0.1", port, "/api/v1/health/headers", 5000)).headers["x-probe"])
        assertEquals(403, assertNotNull(peerHttpGet("127.0.0.1", port, "/api/v1/health/status", 5000)).statusCode)
        val post = assertNotNull(peerHttpPost("127.0.0.1", port, "/api/v1/health/echo", "{\"a\":1}", "application/json", 5000))
        assertEquals("{\"a\":1}|application/json", post.body)
    }

    @Test fun streamingDownloadDeliversEveryByteAndResumesFromAnOffset() = withServer<Unit> { port ->
        val received = ArrayList<Byte>()
        var status = 0
        val result = peerHttpGetStreaming("127.0.0.1", port, "/api/v1/health/big", 5000, 5000, { buffer, length ->
            for (i in 0 until length) received.add(buffer[i])
        }, { status = it })
        assertEquals(200, assertNotNull(result).statusCode)
        assertEquals(200, status)
        assertContentEquals(big, received.toByteArray())
        val tail = ArrayList<Byte>()
        peerHttpGetStreaming("127.0.0.1", port, "/api/v1/health/big?offset=1000000", 5000, 5000, { buffer, length ->
            for (i in 0 until length) tail.add(buffer[i])
        })
        assertContentEquals(big.copyOfRange(1_000_000, big.size), tail.toByteArray())
    }

    @Test fun uploadFromFileSendsTheRequestedRangeWithAContentLength() = withServer<Unit> { port ->
        val file = createTempFile("fa-up", ".bin")
        file.writeBytes(big)
        val progress = ArrayList<Long>()
        val response = assertNotNull(
            peerHttpUploadFromFile("127.0.0.1", port, "/api/v1/health/upload", "application/octet-stream", file.path, 100_000, 900_000, 5000, 5000) { sent, _ -> progress.add(sent) }
        )
        assertEquals("900000:${checksum(big, 100_000, 1_000_000)}", response.body)
        assertTrue(progress.isNotEmpty() && progress.last() == 1_000_000L)
        file.deleteIfExists()
    }

    @Test fun uploadFromChannelWorksWithAndWithoutAKnownLength() = withServer<Unit> { port ->
        for (length in listOf<Long?>(big.size.toLong(), null)) {
            val chunks = Channel<ByteArray>(2)
            val sender = CoroutineScope(Dispatchers.Default).launchSend(chunks, big)
            val response = assertNotNull(
                peerHttpUploadFromChannel("127.0.0.1", port, "/api/v1/health/upload", "application/octet-stream", chunks, 5000, 5000, length)
            )
            assertEquals("${big.size}:${checksum(big)}", response.body, "length=$length")
            sender.join()
        }
    }

    @Test fun aPinnedOnlyRouteIsNeverSentAsPlainHttp() = withServer<Unit> { port ->
        assertNull(peerHttpGet("127.0.0.1", port, "/api/v1/devices", 1000))
    }

    @Test fun refusedConnectIsDetectedAndOtherFailuresAreNull() = withServer<Unit> { port ->
        assertFalse(peerConnectRefused("127.0.0.1", port, 1000))
        val closed = com.fileapex.network.loopback.openLoopbackServer(1).let { s -> s.port.also { s.close() } }
        assertTrue(peerConnectRefused("127.0.0.1", closed, 1000))
        assertNull(peerHttpGet("127.0.0.1", closed, "/api/v1/health/hello", 1000))
        assertNull(peerHttpUploadFromChannel("127.0.0.1", closed, "/api/v1/health/upload", "a/b", Channel(1), 500, 500, 1))
    }
}

private fun CoroutineScope.launchSend(channel: Channel<ByteArray>, data: ByteArray) = launch {
    var offset = 0
    while (offset < data.size) {
        val end = minOf(offset + 65_536, data.size)
        channel.send(data.copyOfRange(offset, end))
        offset = end
    }
    channel.close()
}
