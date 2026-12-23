package com.fileapex.network

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.di.PairSide
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.membership.PairSecretAgreement
import com.fileapex.membership.PairSecretMessage
import com.fileapex.util.TestPorts
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FA-116: a pair secret travels only over the pinned TLS front, between two members, and nowhere else. */
class PairSecretOverTlsTest {
    private val honor = PairSide("honor", "mac") { System.currentTimeMillis() }
    private val mac = PairSide("mac", "honor") { System.currentTimeMillis() }
    private lateinit var peer: PinnedPeerFixture
    private var serverAgreement: () -> PairSecretAgreement? = { mac.agreement }
    private var member = true
    /** While any bridge is up the client may dial 127.0.0.1; the fixture's own port stays a TLS route. */
    private val loopbackRoutePort = TestPorts.next()
    private var bridgePort = 0

    @Before
    fun start() = runBlocking {
        honor.start(); mac.start()
        honor.peerKey = mac.keys.publicKeyBase64()
        mac.peerKey = honor.keys.publicKeyBase64()
        peer = PinnedPeerFixture("honor") { port, bridge ->
            bridgePort = bridge
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridge,
                identityProvider = { LocalIdentity(deviceId = "mac", deviceName = "Test", rootPath = System.getProperty("java.io.tmpdir"), sharePort = port) },
                isRosterMember = { member && it == "honor" },
                pairSecrets = { serverAgreement() },
                onLog = { _, _ -> }
            )
        }.also { it.start() }
        IrohBridgePorts.add(loopbackRoutePort)
    }

    @After
    fun stop() {
        IrohBridgePorts.remove(loopbackRoutePort)
        peer.stop()
        honor.db.close(); mac.db.close()
    }

    /** The route table names the fixture's server by its port. */
    private fun device(port: Int = peer.httpPort, id: String = "fixture-server-${peer.httpPort}") =
        PairedDeviceEntity(deviceId = id, deviceName = "Mac", lastKnownIp = "127.0.0.1", port = port, publicKeyHash = "", rootPath = "/")

    private fun link(port: Int = peer.httpPort) = PairSecretLink(FileApexClient(localDeviceId = { "honor" })) { it.lastKnownIp to port }

    private suspend fun agree(device: PairedDeviceEntity, port: Int = peer.httpPort): Boolean? =
        link(port).over(device) { route -> honor.agreement.agree("mac") { route.secret(it) } }

    private val body = Json.encodeToString(PairSecretMessage.serializer(), PairSecretMessage(renew = true))

    private fun post(connection: java.net.HttpURLConnection, body: String = this.body): Int {
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray()) }
        return try { connection.responseCode } finally { connection.disconnect() }
    }

    @Test
    fun twoDevicesAgreeOverTheRealConnection() = runBlocking {
        assertEquals(true, agree(device()))
        assertTrue(honor.agreement.settled("mac"))
        assertTrue(mac.agreement.settled("honor"))
        assertEquals("hello", mac.open(honor.seal("hello")!!))
    }

    @Test
    fun withoutAPinnedRouteNothingIsSent() = runBlocking {
        assertNull(agree(device(port = TestPorts.next()), port = TestPorts.next()))
        assertNull("a route of another device is not this one's", agree(device(id = "someone-else")))
        assertNull(PairSecretLink(FileApexClient(localDeviceId = { "honor" })) { null }.over(device()) { true })
        assertEquals(emptyList<Any>(), honor.rows())
    }

    @Test
    fun plainHttpIsRefused() {
        val code = post(peer.anonymous("/api/v1/pair/secret?from=honor"))
        assertTrue("got $code", code == 401 || code == 403)
    }

    /** An Iroh stream proves who calls but its key exchange is classical, so its caller carries no certificate pin. */
    @Test
    fun anIrohStreamIsRefused() = runBlocking {
        IrohStyleBridge(bridgePort, "honor", pin = "").use { bridge ->
            val url = java.net.URI("http://127.0.0.1:${bridge.port}/api/v1/pair/secret").toURL()
            assertEquals(403, post(url.openConnection() as java.net.HttpURLConnection))
        }
        assertEquals(emptyList<Any>(), mac.rows())
    }

    @Test
    fun aDeviceThatIsNoLongerAMemberIsRefused() {
        member = false
        assertEquals(401, post(peer.connection("/api/v1/pair/secret")))
    }

    @Test
    fun theChainDecidesWhoIsAMemberWhateverTheRosterSays() = runBlocking {
        mac.remove()
        assertEquals(409, post(peer.connection("/api/v1/pair/secret")))
        assertEquals(emptyList<Any>(), mac.rows())
    }

    @Test
    fun aDeviceWhoseTlsIsNotPostQuantumHasNoSuchRoute() = runBlocking {
        serverAgreement = { null }
        assertEquals(404, post(peer.connection("/api/v1/pair/secret")))
        assertFalse(agree(device())!!)
        assertEquals("no secret was made for it", emptyList<Any>(), honor.rows())
    }

    @Test
    fun damagedAndOversizedMessagesAreRefused() {
        assertEquals(400, post(peer.connection("/api/v1/pair/secret"), "not json"))
        assertEquals(413, post(peer.connection("/api/v1/pair/secret"), """{"id":"${"x".repeat(9_000)}"}"""))
        assertEquals(409, post(peer.connection("/api/v1/pair/secret"), """{"id":"00112233aabbccdd","state":"PENDING","proof":"AAAA","secret":"AAAA"}"""))
        runBlocking { assertEquals(emptyList<Any>(), mac.rows()) }
    }
}
