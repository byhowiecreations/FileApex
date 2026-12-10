package com.fileapex.security.tls

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.util.TestPorts
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.io.File
import java.io.IOException
import java.net.Socket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A peer pinned to the old key follows a real rotation of the server's store, the way the chain `TLS_PIN` record moves it. */
class TlsKeyRotationEndToEndTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var serverStore: TlsIdentityStore
    private lateinit var clientStore: TlsIdentityStore
    private lateinit var clientIdentity: TlsIdentity
    private lateinit var http: EmbeddedServer<*, *>
    private lateinit var front: TlsFrontServer
    private var httpPort = 0
    private var bridgePort = 0
    private var tlsPort = 0

    private val directory = object : TlsPeerDirectory {
        override fun deviceIdForPin(pin: String) = if (pin == clientIdentity.pin) "dev-client" else null
    }

    private fun startFront() {
        front = TlsFrontServer({ serverStore.getOrCreate() }, directory, "127.0.0.1", 0, bridgePort) { _, _ -> }
        tlsPort = front.start()
        Thread.sleep(300)
    }

    @Before
    fun setUp() {
        serverStore = TlsIdentityStore(File(temp.root, "server"), emptyList())
        clientStore = TlsIdentityStore(File(temp.root, "client"), emptyList())
        clientIdentity = clientStore.getOrCreate()
        PeerTlsConnector.configure { clientStore }
        httpPort = TestPorts.next()
        bridgePort = TestPorts.next()
        http = embeddedServer(CIO, configure = {
            connector { port = httpPort; host = "127.0.0.1" }
            connector { port = bridgePort; host = "127.0.0.1" }
        }) {
            routing { get("/who") { call.respondText(TlsBridgeRegistry.lookup(call.request.local.remotePort)?.deviceId.orEmpty()) } }
        }.start(wait = false)
        startFront()
    }

    @After
    fun tearDown() {
        front.stop()
        http.stop(0, 0)
        PeerTlsRoutes.update(emptyList())
        PeerTlsStatus.dismiss("dev-server")
    }

    private fun route(pin: String, alt: String = "") = PeerTlsRoutes.update(
        listOf(
            PairedDeviceEntity(
                deviceId = "dev-server", deviceName = "Server", lastKnownIp = "127.0.0.1", port = httpPort,
                publicKeyHash = "", rootPath = "/", tlsPin = pin, tlsPinAlt = alt, tlsPort = tlsPort
            )
        )
    )

    private fun reached(): Boolean = runCatching {
        PeerTlsConnector.connect(Socket(), "127.0.0.1", httpPort, 5000).use {
            it.soTimeout = 5000
            it.getOutputStream().apply { write("GET /who HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            it.getInputStream().readBytes().toString(Charsets.ISO_8859_1).contains("dev-client")
        }
    }.getOrElse { if (it is IOException) false else throw it }

    @Test
    fun aPeerFollowsARotationOnlyThroughTheNewPinAndTheOldOneIsRefused() {
        val old = serverStore.getOrCreate()
        route(old.pin)
        assertTrue("reachable before the rotation", reached())

        val fresh = serverStore.regenerate()
        front.stop()
        startFront()
        assertNotEquals(old.pin, fresh.pin)
        route(old.pin)
        assertFalse("the old pin no longer reaches the server", reached())

        route(fresh.pin, alt = old.pin)
        assertTrue("the new pin, as the chain record sets it, reaches the server", reached())
    }

    @Test
    fun theProofTheOldKeySignedIsAcceptedOnlyForThePeerThatPinnedTheOldKey() {
        val old = serverStore.getOrCreate()
        val fresh = serverStore.regenerate()
        val proof = serverStore.currentRotationProof(fresh)!!
        val now = System.currentTimeMillis()
        assertTrue(TlsRotation.verify(proof, setOf(old.pin), fresh.pin, now))
        assertFalse(TlsRotation.verify(proof, setOf(TlsIdentityFactory.generate().pin), fresh.pin, now))
        assertFalse(TlsRotation.verify(proof, setOf(old.pin), TlsIdentityFactory.generate().pin, now))
        assertEquals(fresh.pin, serverStore.getOrCreate().pin)
    }
}
