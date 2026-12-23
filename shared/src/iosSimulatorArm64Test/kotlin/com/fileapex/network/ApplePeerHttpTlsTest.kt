@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.domain.presence.PeerRefusals
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.security.tls.IosTlsFront
import com.fileapex.security.tls.PeerTlsRoutes
import com.fileapex.security.tls.PeerTlsStatus
import com.fileapex.security.tls.TlsPeerDirectory
import com.fileapex.security.tls.TlsPinFormat
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApplePeerHttpTlsTest {
    private val serverLabel = "http-tls-server"

    @AfterTest fun cleanKeychain() {
        FATlsIdentity.deleteWithLabel(serverLabel)
        AppleTlsIdentityStore.delete()
    }

    private class Directory(private val paired: Map<String, String>) : TlsPeerDirectory {
        override fun deviceIdForPin(pin: String): String? = paired[pin]
    }

    private fun pinOf(identity: FATlsIdentity) = TlsPinFormat.ofSpki(identity.spki.toByteArray())

    private fun withPinnedServer(pairClient: Boolean, routePin: (FATlsIdentity) -> String, block: suspend (httpPort: Int) -> Unit) = runBlocking<Unit> {
        FATlsIdentity.deleteWithLabel(serverLabel)
        val serverIdentity = assertNotNull(FATlsIdentity.createWithLabel(serverLabel, 730))
        val client = AppleTlsIdentityStore.getOrCreate()
        val http = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            routing {
                get("/api/v1/devices") { call.respondText("pinned-ok") }
                post("/api/v1/transfer") { call.respondText("echo:" + call.request.headers["X-FileApex-Pin"]) }
            }
        }
        http.start(wait = false)
        val httpPort = http.engine.resolvedConnectors().first().port
        val directory = Directory(if (pairClient) mapOf(pinOf(client) to "me") else emptyMap())
        val front = IosTlsFront(serverIdentity, directory, 0, httpPort, { false }) { _, _ -> }
        val tlsPort = front.start()
        val hold = PeerTlsRoutes.holdRoute("server-device", setOf(routePin(serverIdentity)), "127.0.0.1", httpPort, tlsPort)
        try {
            block(httpPort)
        } finally {
            hold.close()
            front.stop()
            http.stop(100, 500)
        }
    }

    @Test fun pinnedRoutesReachTheServerOverMutualTlsAndNeverOverPlainHttp() = withPinnedServer(true, { pinOf(it) }) { port ->
        val get = assertNotNull(peerHttpGet("127.0.0.1", port, "/api/v1/devices", 5000))
        assertEquals(200, get.statusCode)
        assertEquals("pinned-ok", get.body)
        val post = assertNotNull(peerHttpPost("127.0.0.1", port, "/api/v1/transfer?pin=1234", "{}", "application/json", 5000))
        assertEquals("echo:1234", post.body)
    }

    @Test fun aServerKeyThatIsNotPinnedFailsTheRequestAndRaisesAKeyChangePrompt() = withPinnedServer(true, { "0".repeat(64) }) { port ->
        assertNull(peerHttpGet("127.0.0.1", port, "/api/v1/devices", 5000))
        assertTrue(PeerTlsStatus.prompts.value.any { it.deviceId == "server-device" })
    }

    @Test fun aServerKeyThatIsNotPinnedIsNeverCountedAsThePeerRefusingThisDevice() = withPinnedServer(true, { "0".repeat(64) }) { port ->
        val resolved = mutableListOf<String>()
        val original = PeerRefusals.resolve
        PeerRefusals.resolve = { host, routePort -> resolved += host; original(host, routePort) }
        try {
            assertNull(peerHttpGet("127.0.0.1", port, "/api/v1/devices", 5000))
        } finally {
            PeerRefusals.resolve = original
        }
        assertTrue(resolved.isEmpty(), "a key mismatch found by this device is not a refusal by the peer")
    }

    @Test fun aClientTheServerHasNotPairedIsRefused() = withPinnedServer(false, { pinOf(it) }) { port ->
        assertNull(peerHttpGet("127.0.0.1", port, "/api/v1/devices", 3000))
    }
}
