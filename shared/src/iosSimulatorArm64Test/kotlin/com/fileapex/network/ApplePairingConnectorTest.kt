@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.platform.currentTimeMillis
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.security.tls.IosTlsFront
import com.fileapex.security.tls.KeychainBlob
import com.fileapex.security.tls.TlsPeerDirectory
import com.fileapex.security.tls.TlsPinFormat
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class ApplePairingConnectorTest {
    private class MemoryBlob : KeychainBlob {
        var bytes: ByteArray? = null
        override fun read() = bytes
        override fun write(bytes: ByteArray) { this.bytes = bytes }
        override fun delete() { bytes = null }
    }

    private val serverLabel = "pairing-connector-server"
    private val tls = AppleTlsIdentityStore("pairing-connector-client", MemoryBlob(), ::currentTimeMillis)

    @AfterTest fun clean() {
        FATlsIdentity.deleteWithLabel(serverLabel)
        tls.delete()
    }

    private val scanner = PairedDeviceEntity(
        deviceId = "joiner-1", deviceName = "Phone", lastKnownIp = "192.168.1.50", port = 8080,
        publicKeyHash = "", rootPath = "/", tlsPin = "", tlsPort = 8081
    )

    private fun exchange(port: Int) = SecurePairingExchange("127.0.0.1", port, "host-test", scanner, "", 10_000L)

    private fun withHost(block: suspend (tlsPort: Int, hostPin: String) -> Unit) = runBlocking<Unit> {
        FATlsIdentity.deleteWithLabel(serverLabel)
        val server = assertNotNull(FATlsIdentity.createWithLabel(serverLabel, 730))
        val http = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            routing { post("/api/v1/pairing/test") { call.respondText("echo:" + call.receiveText(), status = io.ktor.http.HttpStatusCode.Created) } }
        }
        http.start(wait = false)
        val bridge = http.engine.resolvedConnectors().first().port
        val directory = object : TlsPeerDirectory { override fun deviceIdForPin(pin: String): String? = null }
        val front = IosTlsFront(server, directory, 0, bridge, { true }) { _, _ -> }
        val port = front.start()
        try {
            block(port, TlsPinFormat.ofSpki(server.spki.toByteArray()))
        } finally {
            front.stop()
            http.stop(100, 500)
        }
    }

    @Test fun theFirstHostKeyIsTakenReportedAndTheRequestAnswered() = withHost { port, hostPin ->
        val connection = ApplePairingConnector(tls).connect(exchange(port), "")
        assertEquals(hostPin, connection.hostPin)
        val reply = connection.post("/api/v1/pairing/test", "hello")
        assertEquals(201, reply.status)
        assertEquals("echo:hello", reply.body)
    }

    @Test fun anExpectedPinThatMatchesIsAccepted() = withHost { port, hostPin ->
        assertEquals(hostPin, ApplePairingConnector(tls).connect(exchange(port), hostPin).hostPin)
    }

    @Test fun aHostKeyOtherThanTheExpectedOneIsRefused() = withHost { port, _ ->
        assertFailsWith<PairingCertificateException> { ApplePairingConnector(tls).connect(exchange(port), "0".repeat(64)) }
    }

    @Test fun anUnreachableHostIsAnIoFailureNotACertificateFailure() = runBlocking<Unit> {
        assertFailsWith<kotlinx.io.IOException> { ApplePairingConnector(tls).connect(exchange(1), "") }
    }
}
