package com.fileapex.push

import com.sun.net.httpserver.HttpServer
import com.fileapex.network.FileApexHttpClientFactory
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the relay is told, and how its answers are read. */
class PushRelayClientTest {
    private var status = 200
    private val bodies = mutableListOf<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/push") { exchange ->
            bodies += exchange.requestBody.readBytes().decodeToString()
            exchange.sendResponseHeaders(status, -1)
            exchange.close()
        }
        start()
    }
    private val client = PushRelayClient({ http }, { "MacBook" }, "http://127.0.0.1:${server.address.port}/api/push")
    private val http = FileApexHttpClientFactory.create()
    private val address = PushAddress("ab".repeat(32), sandbox = true)

    @After fun stop() { server.stop(0); http.close() }

    private fun push() = runBlocking { client.fileWaiting(address) }

    @Test fun itIsToldTheAddressAndTheNameAndNothingElse() {
        assertEquals(PushResult.Sent, push())
        assertEquals(listOf("""{"token":"${address.token}","sandbox":true,"name":"MacBook"}"""), bodies)
    }

    @Test fun aGoneAddressIsToldApartFromAFailure() {
        status = 410
        assertEquals(PushResult.Dead, push())
        status = 429
        assertEquals(PushResult.Failed, push())
        server.stop(0)
        assertEquals(PushResult.Failed, push())
    }
}
