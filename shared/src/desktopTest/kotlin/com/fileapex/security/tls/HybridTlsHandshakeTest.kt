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
 * Runs on a JDK 27 launcher (desktopHybridTlsTest): the production sockets offer SecP384r1MLKEM1024 first, then X25519MLKEM768 and no classical group, so
 * the handshake settles on the smaller hybrid for a peer that lacks the stronger group and a classical-only peer is refused. The groups are read from the real ClientHello and
 * ServerHello bytes between the production connector and the production front server. The one exception is an iPhone below iOS 26,
 * whose TLS has no hybrid group: X25519 is accepted from it, and from a device that is being paired.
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

    private val classicalPeers = mutableSetOf<String>()
    private var clientPaired = true
    private var pairingOpen = false

    private val directory = object : TlsPeerDirectory {
        override fun deviceIdForPin(pin: String) = if (clientPaired && pin == clientIdentity.pin) "dev-client" else null
        override fun usesClassicalKeyExchange(deviceId: String) = deviceId in classicalPeers
        override val hasClassicalPeers get() = classicalPeers.isNotEmpty()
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
        front = TlsFrontServer({ serverIdentity }, directory, "127.0.0.1", 0, bridgePort, allowUnpinned = { pairingOpen }) { _, _ -> }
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

    private fun offeredSuites(clientHello: ByteArray): List<Int> {
        var p = 4 + 2 + 32
        p += 1 + (clientHello[p].toInt() and 255)
        val length = u16(clientHello, p)
        return (p + 2 until p + 2 + length step 2).map { u16(clientHello, it) }
    }

    private fun selectedSuite(serverHello: ByteArray): Int {
        var p = 4 + 2 + 32
        p += 1 + (serverHello[p].toInt() and 255)
        return u16(serverHello, p)
    }

    private fun routeThrough(proxy: ServerSocket) = PeerTlsRoutes.update(
        listOf(
            PairedDeviceEntity(
                deviceId = "dev-server", deviceName = "Server", lastKnownIp = "127.0.0.1", port = httpPort,
                publicKeyHash = "", rootPath = "/", tlsPin = serverIdentity.pin, tlsPort = proxy.localPort
            )
        )
    )

    private fun legacyPeerHandshake(proxy: ServerSocket, groups: Array<String>?) {
        val (keyManagers, _) = PeerTlsConnector.clientIdentityForTest()
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply { init(keyManagers, arrayOf(trustAll), null) }
        (context.socketFactory.createSocket("127.0.0.1", proxy.localPort) as SSLSocket).use {
            it.soTimeout = 5000
            it.sslParameters = SSLParameters().apply {
                protocols = arrayOf("TLSv1.3")
                if (groups != null) namedGroups = groups
            }
            it.startHandshake()
            assertEquals("TLSv1.3", it.session.protocol)
        }
    }

    @Test
    fun coreConnectionOffersOnlyTheAes256SuiteAndTheStrongestHybridFirst() {
        val capture = Capture()
        val proxy = capturingProxy(capture)
        routeThrough(proxy)
        PeerTlsConnector.connect(Socket(), "127.0.0.1", httpPort, 5000).use { }
        val hello = capture.clientHello.get(5, TimeUnit.SECONDS)
        assertEquals(listOf(TLS_AES_256_GCM_SHA384), offeredSuites(hello).filter { it in TLS13_SUITES })
        assertEquals(listOf(SECP384R1_MLKEM1024, X25519_MLKEM768), offeredGroups(hello).filter { it in KEY_EXCHANGE_GROUPS })
        assertTrue("no classical group is offered", offeredGroups(hello).none { it in CLASSICAL_GROUPS })
        val serverHello = capture.serverHello.get(5, TimeUnit.SECONDS)
        assertEquals(SECP384R1_MLKEM1024, selectedGroup(serverHello))
        assertEquals(TLS_AES_256_GCM_SHA384, selectedSuite(serverHello))
    }

    @Test
    fun serverStillNegotiatesTheSmallerHybridWithAPeerThatLacksTheStrongerGroup() {
        val capture = Capture()
        legacyPeerHandshake(capturingProxy(capture), arrayOf("X25519MLKEM768", "x25519"))
        assertEquals(X25519_MLKEM768, selectedGroup(capture.serverHello.get(5, TimeUnit.SECONDS)))
    }

    @Test
    fun serverRefusesAPeerThatOffersClassicalGroupsOnly() {
        assertRefused { legacyPeerHandshake(capturingProxy(Capture()), arrayOf("x25519", "secp256r1")) }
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
        assertEquals("the strongest hybrid is the first group offered", SECP384R1_MLKEM1024, groups.first())
        assertTrue("the smaller hybrid stays offered for peers without the stronger one", X25519_MLKEM768 in groups)
        assertTrue("classical X25519 is not offered", X25519 !in groups)
        assertEquals(SECP384R1_MLKEM1024, selectedGroup(capture.serverHello.get(5, TimeUnit.SECONDS)))
    }

    @Test
    fun peerThatOffersOnlyX25519IsRefused() {
        assertRefused { legacyPeerHandshake(capturingProxy(Capture()), arrayOf("x25519")) }
    }

    /** The status line the front server's HTTP side sends to a peer that offers [groups]; empty when it closes the connection instead. */
    private fun answerTo(proxy: ServerSocket, groups: Array<String>): String {
        val (keyManagers, _) = PeerTlsConnector.clientIdentityForTest()
        val context = SSLContext.getInstance("TLS").apply { init(keyManagers, arrayOf(PinnedServerTrustManager(setOf(serverIdentity.pin))), null) }
        return try {
            (context.socketFactory.createSocket("127.0.0.1", proxy.localPort) as SSLSocket).use {
                it.soTimeout = 5000
                it.sslParameters = SSLParameters().apply { protocols = arrayOf("TLSv1.3"); namedGroups = groups }
                it.outputStream.apply { write("GET /who HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
                it.inputStream.bufferedReader().readLine().orEmpty()
            }
        } catch (_: java.io.IOException) {
            ""
        }
    }

    @Test
    fun aPairedOlderIphoneIsServedOverX25519() {
        classicalPeers += "dev-client"
        val capture = Capture()
        assertEquals("HTTP/1.1 200 OK", answerTo(capturingProxy(capture), arrayOf("x25519", "secp256r1")))
        assertEquals(X25519, selectedGroup(capture.serverHello.get(5, TimeUnit.SECONDS)))
    }

    @Test
    fun anotherPairedDeviceIsRefusedOverX25519EvenWhenAnOlderIphoneIsPaired() {
        classicalPeers += "dev-old-iphone"
        assertEquals("", answerTo(capturingProxy(Capture()), arrayOf("x25519")))
    }

    @Test
    fun anotherPairedDeviceIsRefusedOverX25519WhilePairingIsOpen() {
        pairingOpen = true
        assertEquals("", answerTo(capturingProxy(Capture()), arrayOf("x25519")))
    }

    @Test
    fun aDeviceBeingPairedMayUseX25519OnlyWhilePairingIsOpen() {
        clientPaired = false
        assertEquals("", answerTo(capturingProxy(Capture()), arrayOf("x25519")))
        pairingOpen = true
        assertEquals("HTTP/1.1 200 OK", answerTo(capturingProxy(Capture()), arrayOf("x25519")))
    }

    @Test
    fun aPeerThatOffersAHybridAlwaysGetsItWhateverItPrefersAndWhateverItSaid() {
        classicalPeers += "dev-client"
        pairingOpen = true
        val capture = Capture()
        assertEquals("HTTP/1.1 200 OK", answerTo(capturingProxy(capture), arrayOf("x25519", "X25519MLKEM768")))
        assertEquals(X25519_MLKEM768, selectedGroup(capture.serverHello.get(5, TimeUnit.SECONDS)))
    }

    @Test
    fun aConnectionThatDoesNotStartWithAReadableHelloIsClosedAndTheServerGoesOn() {
        classicalPeers += "dev-client"
        for (noise in listOf("GET / HTTP/1.1\r\n\r\n".toByteArray(), byteArrayOf(22, 3, 1, 0, 4, 1, 0, 0, 0), byteArrayOf(22, 3, 1, -1, -1))) {
            Socket("127.0.0.1", tlsPort).use {
                it.soTimeout = 5000
                it.getOutputStream().apply { write(noise); flush() }
                it.shutdownOutput()
                val left = try { it.getInputStream().readBytes().size } catch (_: java.io.IOException) { 0 }
                assertTrue("only an alert may come back", left <= 7)
            }
        }
        assertEquals("HTTP/1.1 200 OK", answerTo(capturingProxy(Capture()), arrayOf("X25519MLKEM768")))
    }

    /** What an iPhone below iOS 26 is as a server: TLS 1.3 with classical groups only. */
    private fun olderIphoneListener(): ServerSocket {
        val store = java.security.KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("tls", serverIdentity.privateKey, CharArray(0), arrayOf(serverIdentity.certificate))
        }
        val keys = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }.keyManagers
        val context = SSLContext.getInstance("TLS").apply { init(keys, null, null) }
        val listener = context.serverSocketFactory.createServerSocket(0, 5, InetAddress.getByName("127.0.0.1")) as javax.net.ssl.SSLServerSocket
        listener.sslParameters = listener.sslParameters.apply { namedGroups = arrayOf("x25519", "secp256r1") }
        Thread {
            while (!listener.isClosed) {
                try { listener.accept().use { (it as SSLSocket).startHandshake(); it.outputStream.write(1); it.inputStream.read() } } catch (_: java.io.IOException) { }
            }
        }.apply { isDaemon = true }.start()
        return listener
    }

    private fun routeTo(port: Int, protocols: List<String>) = PeerTlsRoutes.update(
        listOf(
            PairedDeviceEntity(
                deviceId = "dev-phone", deviceName = "iPhone", lastKnownIp = "127.0.0.1", port = httpPort, publicKeyHash = "", rootPath = "/",
                os = "ios", tlsPin = serverIdentity.pin, tlsPort = port,
                supportedProtocolsJson = com.fileapex.domain.peer.PeerNodeStateMapper.encodeProtocols(protocols)
            )
        )
    )

    @Test
    fun anOlderIphoneIsCalledWithX25519AsTheLastChoiceAndAnotherDeviceIsNot() {
        olderIphoneListener().use { phone ->
            routeTo(phone.localPort, com.fileapex.domain.peer.PeerNodeProtocols.DEFAULT + ClassicalKeyExchange.MARKER)
            PeerTlsConnector.connect(Socket(), "127.0.0.1", httpPort, 5000).use { assertEquals(1, it.getInputStream().read()) }
            routeTo(phone.localPort, com.fileapex.domain.peer.PeerNodeProtocols.DEFAULT)
            assertRefused { PeerTlsConnector.connect(Socket(), "127.0.0.1", httpPort, 5000).use { } }
        }
    }

    @Test
    fun aCallToAPeerThatSaidClassicalStillGetsTheHybridWhereThePeerHasIt() {
        val capture = Capture()
        routeTo(capturingProxy(capture).localPort, com.fileapex.domain.peer.PeerNodeProtocols.DEFAULT + ClassicalKeyExchange.MARKER)
        PeerTlsConnector.connect(Socket(), "127.0.0.1", httpPort, 5000).use { }
        val offered = offeredGroups(capture.clientHello.get(5, TimeUnit.SECONDS))
        assertEquals(listOf(SECP384R1_MLKEM1024, X25519_MLKEM768, X25519), offered.filter { it in KEY_EXCHANGE_GROUPS })
        assertEquals(SECP384R1_MLKEM1024, selectedGroup(capture.serverHello.get(5, TimeUnit.SECONDS)))
    }

    @Test
    fun pairingWithAnOlderIphoneThatHostsWorksOnlyWhenItSaidSo() {
        olderIphoneListener().use { phone ->
            fun pair(classical: Boolean) = com.fileapex.network.TlsExchange.connect("127.0.0.1", phone.localPort, 5000, serverIdentity.pin, emptyList(), classical)
            pair(classical = true).first.use { assertEquals(1, it.inputStream.read()) }
            assertRefused { pair(classical = false).first.close() }
        }
    }

    private fun assertRefused(handshake: () -> Unit) {
        val refused = try { handshake(); false } catch (_: java.io.IOException) { true }
        assertTrue("a classical-only handshake must be refused", refused)
    }

    private companion object {
        const val EXT_SUPPORTED_GROUPS = 10
        const val EXT_KEY_SHARE = 51
        const val X25519 = 0x001d
        const val X25519_MLKEM768 = 0x11ec
        const val SECP384R1_MLKEM1024 = 0x11ed
        const val TLS_AES_256_GCM_SHA384 = 0x1302
        val TLS13_SUITES = setOf(0x1301, 0x1302, 0x1303)
        val KEY_EXCHANGE_GROUPS = setOf(X25519, X25519_MLKEM768, SECP384R1_MLKEM1024)
        val CLASSICAL_GROUPS = setOf(0x001d, 0x0017, 0x0018, 0x0019)
    }
}
