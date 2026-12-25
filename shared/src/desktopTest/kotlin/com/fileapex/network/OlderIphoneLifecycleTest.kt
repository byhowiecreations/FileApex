package com.fileapex.network

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.LocalDeviceRef
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.pairing.LanPairingDiscovery
import com.fileapex.domain.pairing.PairingConfirmations
import com.fileapex.domain.pairing.PairingCoordinator
import com.fileapex.domain.pairing.PairingPayload
import com.fileapex.domain.pairing.SecurePairingProof
import com.fileapex.domain.pairing.SecurePairingSessions
import com.fileapex.domain.peer.PeerNodeProtocols
import com.fileapex.security.tls.ClassicalKeyExchange
import com.fileapex.security.tls.LocalTlsInfo
import com.fileapex.security.tls.PeerTlsConnector
import com.fileapex.security.tls.PinnedServerTrustManager
import com.fileapex.security.tls.PlainTlsVault
import com.fileapex.security.tls.RosterTlsPeerDirectory
import com.fileapex.security.tls.TlsFrontServer
import com.fileapex.security.tls.TlsIdentityStore
import com.fileapex.util.TestPorts
import java.io.File
import java.io.IOException
import java.nio.file.Files
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Runs on the JDK 27 launcher. A device whose TLS offers X25519 alone goes through pairing, use, removal and pairing again
 * against the production server, front, coordinator, repository and a real database. Only the phone is simulated.
 */
class OlderIphoneLifecycleTest {
    private val hostStore = TlsIdentityStore(Files.createTempDirectory("host-tls").toFile(), listOf(PlainTlsVault))
    private val phoneStore = TlsIdentityStore(Files.createTempDirectory("phone-tls").toFile(), listOf(PlainTlsVault))
    private val secret = SecurePairingProof.newSecretHex()
    private val directory = RosterTlsPeerDirectory()
    private lateinit var db: FileApexDatabase
    private lateinit var repo: DeviceRepository
    private lateinit var server: FileApexServer
    private lateinit var front: TlsFrontServer
    private var tlsPort = 0
    private var httpPort = 0

    @Before
    fun start() {
        SecurePairingSessions.clear()
        val file = File.createTempFile("older-iphone", ".db").also { it.deleteOnExit() }
        db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
        repo = DeviceRepository(db.deviceDao(), { LocalDeviceRef("host-test", emptySet()) }, pins = RoomTlsPinStore(db.tlsPinDao()))
        FileApexServices.installMembershipForTest(repo, null)
        httpPort = TestPorts.next()
        val bridgePort = TestPorts.next()
        val identity = { LocalIdentity(deviceId = "host-test", deviceName = "Host", rootPath = System.getProperty("java.io.tmpdir"), sharePort = httpPort) }
        val hostIdentity = hostStore.getOrCreate()
        LocalTlsInfo.pin = hostIdentity.pin
        val coordinator = PairingCoordinator(repo, FileApexClient(), identity, fetchNodeState = { _, _ -> null })
        server = FileApexServer(
            port = httpPort, bridgePort = bridgePort, identityProvider = identity,
            onPairingRespond = { coordinator.handleInboundScanner(it); directory.refresh(repo.pinEntries()) },
            isRosterMember = { repo.hasActiveDevice(it) }
        ).also { it.start() }
        front = TlsFrontServer({ hostIdentity }, directory, "127.0.0.1", 0, bridgePort, allowUnpinned = { LanPairingDiscovery.isHostingPairing() }) { _, _ -> }
        tlsPort = front.start()
        PeerTlsConnector.configure { phoneStore }
    }

    @After
    fun stop() {
        LanPairingDiscovery.stopHost()
        front.stop()
        server.stop()
        SecurePairingSessions.clear()
        FileApexServices.installMembershipForTest(null, null)
        db.close()
    }

    private fun openPairing() = LanPairingDiscovery.startHost(
        PairingPayload(deviceId = "host-test", deviceName = "Host", host = "192.168.1.10", port = httpPort, rootPath = "/", pairingSecret = secret)
    )

    /** A socket that offers X25519 and P-256 only, as Apple's TLS does below version 26. */
    private fun dial(): SSLSocket {
        val context = SSLContext.getInstance("TLS").apply {
            init(PeerTlsConnector.clientIdentity().first, arrayOf(PinnedServerTrustManager(setOf(hostStore.getOrCreate().pin))), null)
        }
        return (context.socketFactory.createSocket("127.0.0.1", tlsPort) as SSLSocket).apply {
            soTimeout = 20_000
            sslParameters = SSLParameters().apply { protocols = arrayOf("TLSv1.3"); namedGroups = arrayOf("x25519", "secp256r1") }
        }
    }

    private val phone = object : PairingConnector {
        override val localPin get() = phoneStore.getOrCreate().pin
        override suspend fun connect(request: SecurePairingExchange, expectedHostPin: String): PairingConnection {
            val socket = dial().apply { startHandshake() }
            return object : PairingConnection {
                override val hostPin = hostStore.getOrCreate().pin
                override suspend fun post(path: String, body: String): PairingReply = socket.use {
                    val bytes = body.encodeToByteArray()
                    it.outputStream.apply {
                        write("POST $path HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes); flush()
                    }
                    TlsExchange.readResponse(it).let { reply -> PairingReply(reply.status, reply.body) }
                }
            }
        }
    }

    private fun exchange(): SecurePairingExchange {
        val joiner = PairedDeviceEntity(deviceId = "phone", deviceName = "iPhone", lastKnownIp = "192.168.1.50", port = 8080, publicKeyHash = "", rootPath = "/", tlsPort = 8081)
        val described = ClassicalKeyExchange.describe(joiner, os = "ios", protocols = PeerNodeProtocols.DEFAULT + ClassicalKeyExchange.MARKER)
        return SecurePairingExchange("127.0.0.1", tlsPort, "host-test", described, "", 20_000L, hostStore.getOrCreate().pin, secret)
    }

    private fun byQr() = runBlocking { SecurePairingClient.runQr(exchange(), phone) }

    private fun byCode(): SecurePairingOutcome = runBlocking {
        val user = CoroutineScope(Dispatchers.IO)
        user.launch {
            PairingConfirmations.board.pendingJoin.filterNotNull().first()
            PairingConfirmations.board.decideHost(true)
        }
        try { SecurePairingClient.runSas(exchange().copy(qrSecret = ""), { true }, phone) } finally { user.cancel() }
    }

    /** The status of an ordinary request, 0 when the connection was closed instead. */
    private fun health(): Int = try {
        dial().use {
            it.outputStream.apply { write("GET /api/v1/health HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            TlsExchange.readResponse(it).status
        }
    } catch (_: IOException) {
        0
    }

    private fun remove() = runBlocking {
        repo.removePermanently("phone", reason = "user_removed", removedBy = "host-test")
        directory.refresh(repo.pinEntries())
    }

    private fun livesThrough(pair: () -> SecurePairingOutcome) {
        val paired = SecurePairingOutcome.Paired(hostStore.getOrCreate().pin)
        assertEquals("a stranger is refused while pairing is closed", 0, health())
        openPairing()
        assertEquals(paired, pair())
        LanPairingDiscovery.stopHost()
        assertEquals("paired, it is served without pairing being open", 200, health())
        remove()
        assertEquals("removed, it is told so", 401, health())
        openPairing()
        assertEquals("a removed device comes back in person", paired, pair())
        LanPairingDiscovery.stopHost()
        assertEquals(200, health())
    }

    @Test
    fun pairedByQrRemovedAndPairedAgain() = livesThrough(::byQr)

    @Test
    fun pairedByCodeRemovedAndPairedAgain() = livesThrough(::byCode)
}
