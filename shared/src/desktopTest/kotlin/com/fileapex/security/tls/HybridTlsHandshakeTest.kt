package com.fileapex.security.tls

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.util.TestPorts
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Runs on a JDK 27 launcher (desktopHybridTlsTest): SunJSSE offers and prefers X25519MLKEM768 from JDK 27 on, and the
 * handshake falls back to X25519 for a peer that offers only that. The groups are read from the real ClientHello and
 * ServerHello bytes between the production connector and the production front server.
 */
class HybridTlsHandshakeTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val serverIdentity = TlsIdentityFactory.generate()
    private lateinit var clientStore: TlsIdentityStore
    private lateinit var clientIdentity: TlsIdentity
    private lateinit var http: EmbeddedServer<*, *>
    private lateinit var front: TlsFrontServer
    private var httpPort = 0
    private var tlsPort = 0

    private val directory = object : TlsPeerDirectory {
        override fun deviceIdForPin(pin: String) = if (pin == clientIdentity.pin) "dev-client" else null
    }

    @Before
    fun setUp() {
        clientStore = TlsIdentityStore(File(temp.root, "client"), emptyList())
        clientIdentity = clientStore.getOrCreate()
        PeerTlsConnector.configure { clientStore }
        httpPort = TestPorts.next()
        val bridgePort = TestPorts.next()
        http = embeddedServer(CIO, configure = {
            connector { port = httpPort; host = "127.0.0.1" }
            connector { port = bridgePort; host = "127.0.0.1" }
        }) {
            routing { get("/who") { call.respondText("ok") } }
        }.start(wait = false)
        front = TlsFrontServer({ serverIdentity }, directory, "127.0.0.1", 0, bridgePort) { _, _ -> }
        tlsPort = front.start()
        Thread.sleep(300)
    }

    @After
    fun tearDown() {
        front.stop()
        http.stop(0, 0)
        PeerTlsRoutes.update(emptyList())
    }

    private class Capture {
        val clientHello = CompletableFuture<ByteArray>()
        val serverHello = CompletableFuture<ByteArray>()
    }

    private fun pump(from: InputStream, to: OutputStream, first: CompletableFuture<ByteArray>) {
        try {
            val header = ByteArray(5)
            DataInputStream(from).readFully(header)
            val body = ByteArray(((header[3].toInt() and 255) shl 8) or (header[4].toInt() and 255))
            DataInputStream(from).readFully(body)
            first.complete(body)
            to.write(header); to.write(body); to.flush()
            val buffer = ByteArray(8192)
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                to.write(buffer, 0, n); to.flush()
            }
        } catch (_: java.io.IOException) {
            first.complete(ByteArray(0))
        } finally {
            runCatching { to.close() }
        }
    }

    private fun capturingProxy(capture: Capture): ServerSocket {
        val listener = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        Thread {
            val client = listener.accept()
            val upstream = Socket("127.0.0.1", tlsPort)
            Thread { pump(client.getInputStream(), upstream.getOutputStream(), capture.clientHello) }.apply { isDaemon = true }.start()
            pump(upstream.getInputStream(), client.getOutputStream(), capture.serverHello)
        }.apply { isDaemon = true }.start()
        return listener
    }

    private fun offeredGroups(clientHello: ByteArray): List<Int> {
        var p = 4 + 2 + 32
        p += 1 + (clientHello[p].toInt() and 255)
        p += 2 + u16(clientHello, p)
        p += 1 + (clientHello[p].toInt() and 255)
        val end = p + 2 + u16(clientHello, p)
        p += 2
        while (p + 4 <= end) {
            val type = u16(clientHello, p)
            val length = u16(clientHello, p + 2)
            if (type == EXT_SUPPORTED_GROUPS) return (p + 6 until p + 4 + length step 2).map { u16(clientHello, it) }
            p += 4 + length
        }
        return emptyList()
    }

    private fun selectedGroup(serverHello: ByteArray): Int {
        var p = 4 + 2 + 32
        p += 1 + (serverHello[p].toInt() and 255)
        p += 3
        val end = p + 2 + u16(serverHello, p)
        p += 2
        while (p + 4 <= end) {
            val type = u16(serverHello, p)
            val length = u16(serverHello, p + 2)
            if (type == EXT_KEY_SHARE) return u16(serverHello, p + 4)
            p += 4 + length
        }
        return -1
    }

    private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 255) shl 8) or (b[at + 1].toInt() and 255)

    @Test
    fun peersOfferAndNegotiateTheHybridGroupThroughTheProductionConnector() {
        val capture = Capture()
        val proxy = capturingProxy(capture)
        PeerTlsRoutes.update(
            listOf(
                PairedDeviceEntity(
                    deviceId = "dev-server", deviceName = "Server", lastKnownIp = "127.0.0.1", port = httpPort,
                    publicKeyHash = "", rootPath = "/", tlsPin = serverIdentity.pin, tlsPort = proxy.localPort
                )
            )
        )
        PeerTlsConnector.connect(Socket(), "127.0.0.1", httpPort, 5000).use { }
        val groups = offeredGroups(capture.clientHello.get(5, TimeUnit.SECONDS))
        assertEquals("hybrid is the first group offered", X25519_MLKEM768, groups.first())
        assertTrue("classical X25519 stays offered as the fallback", X25519 in groups)
        assertEquals(X25519_MLKEM768, selectedGroup(capture.serverHello.get(5, TimeUnit.SECONDS)))
    }

    @Test
    fun peerThatOffersOnlyX25519StillHandshakesAndTheServerFallsBack() {
        val capture = Capture()
        val proxy = capturingProxy(capture)
        val (keyManagers, _) = PeerTlsConnector.clientIdentityForTest()
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply { init(keyManagers, arrayOf(trustAll), null) }
        val socket = context.socketFactory.createSocket("127.0.0.1", proxy.localPort) as SSLSocket
        socket.use {
            it.soTimeout = 5000
            it.sslParameters = SSLParameters().apply { namedGroups = arrayOf("x25519"); protocols = arrayOf("TLSv1.3") }
            it.startHandshake()
            assertEquals("TLSv1.3", it.session.protocol)
        }
        assertEquals(listOf(X25519), offeredGroups(capture.clientHello.get(5, TimeUnit.SECONDS)))
        assertEquals(X25519, selectedGroup(capture.serverHello.get(5, TimeUnit.SECONDS)))
    }

    private companion object {
        const val EXT_SUPPORTED_GROUPS = 10
        const val EXT_KEY_SHARE = 51
        const val X25519 = 0x001d
        const val X25519_MLKEM768 = 0x11ec
    }
}
