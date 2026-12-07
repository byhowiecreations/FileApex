package com.fileapex.security.tls

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.network.TlsExchange
import com.fileapex.util.TestPorts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.security.Provider
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLContextSpi
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLServerSocketFactory
import javax.net.ssl.SSLSessionContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager

/**
 * Android hands the three LAN TLS entry points a bundled Conscrypt provider, so that neither the OS copy nor Play
 * services can decide which TLS stack carries the hybrid key exchange. Here a counting provider stands in for it.
 */
class TlsContextProviderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val created = AtomicInteger()
    private val provider = object : Provider("FileApexCountingTls", "1", "counts SSLContext creations") {
        init {
            putService(object : Service(this, "SSLContext", "TLS", DelegatingSpi::class.java.name, null, null) {
                override fun newInstance(constructorParameter: Any?): Any {
                    created.incrementAndGet()
                    return DelegatingSpi()
                }
            })
        }
    }

    class DelegatingSpi : SSLContextSpi() {
        private val delegate: SSLContext = SSLContext.getInstance("TLS")
        override fun engineInit(km: Array<KeyManager>?, tm: Array<TrustManager>?, sr: SecureRandom?) = delegate.init(km, tm, sr)
        override fun engineGetSocketFactory(): SSLSocketFactory = delegate.socketFactory
        override fun engineGetServerSocketFactory(): SSLServerSocketFactory = delegate.serverSocketFactory
        override fun engineCreateSSLEngine(): SSLEngine = delegate.createSSLEngine()
        override fun engineCreateSSLEngine(host: String?, port: Int): SSLEngine = delegate.createSSLEngine(host, port)
        override fun engineGetServerSessionContext(): SSLSessionContext = delegate.serverSessionContext
        override fun engineGetClientSessionContext(): SSLSessionContext = delegate.clientSessionContext
        override fun engineGetDefaultSSLParameters(): SSLParameters = delegate.defaultSSLParameters
        override fun engineGetSupportedSSLParameters(): SSLParameters = delegate.supportedSSLParameters
    }

    private val serverIdentity = TlsIdentityFactory.generate()
    private lateinit var clientIdentity: TlsIdentity
    private lateinit var front: TlsFrontServer
    private var tlsPort = 0

    @Before
    fun setUp() {
        val clientStore = TlsIdentityStore(File(temp.root, "client"), emptyList())
        clientIdentity = clientStore.getOrCreate()
        PeerTlsConnector.configure { clientStore }
        TlsContexts.provider = provider
        val directory = object : TlsPeerDirectory {
            override fun deviceIdForPin(pin: String) = if (pin == clientIdentity.pin) "dev-client" else null
        }
        front = TlsFrontServer({ serverIdentity }, directory, "127.0.0.1", 0, TestPorts.next()) { _, _ -> }
        tlsPort = front.start()
    }

    @After
    fun tearDown() {
        front.stop()
        TlsContexts.provider = null
        PeerTlsRoutes.update(emptyList())
    }

    @Test
    fun theFrontServerTakesItsContextFromTheInstalledProvider() {
        assertEquals(1, created.get())
    }

    @Test
    fun theConnectorTakesItsContextFromTheInstalledProvider() {
        val httpPort = TestPorts.next()
        PeerTlsRoutes.update(
            listOf(
                PairedDeviceEntity(
                    deviceId = "dev-server", deviceName = "Server", lastKnownIp = "127.0.0.1", port = httpPort,
                    publicKeyHash = "", rootPath = "/", tlsPin = serverIdentity.pin, tlsPort = tlsPort
                )
            )
        )
        val before = created.get()
        PeerTlsConnector.connect(Socket(), "127.0.0.1", httpPort, 5000).use { }
        assertEquals(before + 1, created.get())
    }

    @Test
    fun thePairingExchangeTakesItsContextFromTheInstalledProvider() {
        val before = created.get()
        TlsExchange.connect("127.0.0.1", tlsPort, 5000, serverIdentity.pin, emptyList()).first.use { }
        assertEquals(before + 1, created.get())
    }

    @Test
    fun withoutAProviderTheDefaultTlsContextIsUsed() {
        TlsContexts.provider = null
        assertSame(SSLContext.getInstance("TLS").provider, TlsContexts.newContext().provider)
    }
}
