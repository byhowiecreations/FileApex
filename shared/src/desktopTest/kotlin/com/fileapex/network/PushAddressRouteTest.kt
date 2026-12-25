package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.network.routes.PUSH_ADDRESS_PATH
import com.fileapex.push.PushAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** An iPhone's push address is taken only from the iPhone itself, over its pinned connection. */
class PushAddressRouteTest {
    private val stored = mutableListOf<Pair<String, PushAddress>>()
    private var member = true
    private lateinit var peer: PinnedPeerFixture
    private val address = PushAddress("ab".repeat(32), sandbox = true)

    @Before fun start() {
        peer = PinnedPeerFixture("iphone") { port, bridge ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridge,
                identityProvider = { LocalIdentity(deviceId = "mac", deviceName = "Test", rootPath = System.getProperty("java.io.tmpdir"), sharePort = port) },
                isRosterMember = { member && it == "iphone" },
                storePushAddress = { id, sent -> stored += id to sent },
                onLog = { _, _ -> }
            )
        }.also { it.start() }
    }

    @After fun stop() = peer.stop()

    private fun post(connection: java.net.HttpURLConnection, body: String = """{"token":"${address.token}"}"""): Int {
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray()) }
        return try { connection.responseCode } finally { connection.disconnect() }
    }

    @Test fun theAddressArrivesUnderTheIdTheConnectionProved() = runBlocking {
        val device = PairedDeviceEntity(deviceId = "fixture-server-${peer.httpPort}", deviceName = "Mac", lastKnownIp = "127.0.0.1", port = peer.httpPort, publicKeyHash = "", rootPath = "/")
        val link = PairSecretLink(FileApexClient(localDeviceId = { "iphone" })) { it.lastKnownIp to peer.httpPort }
        // While any bridge is up the client may dial 127.0.0.1; the fixture's own port stays a TLS route.
        val loopback = com.fileapex.util.TestPorts.next()
        com.fileapex.iroh.IrohBridgePorts.add(loopback)
        try {
            assertEquals(true, link.over(device) { it.pushAddress(address) })
        } finally {
            com.fileapex.iroh.IrohBridgePorts.remove(loopback)
        }
        assertEquals(listOf("iphone" to address), stored)
    }

    @Test fun nobodyElseCanSetOne() {
        val plain = post(peer.anonymous("$PUSH_ADDRESS_PATH?from=iphone"))
        assertTrue("got $plain", plain == 401 || plain == 403)
        member = false
        assertEquals(401, post(peer.connection(PUSH_ADDRESS_PATH)))
        assertEquals(emptyList<Any>(), stored)
    }

    @Test fun damagedAndOversizedOnesAreRefused() {
        for (body in listOf("no json", """{"token":"abc"}""", """{"token":"../../${"a".repeat(64)}"}""")) assertEquals(body, 400, post(peer.connection(PUSH_ADDRESS_PATH), body))
        assertEquals(413, post(peer.connection(PUSH_ADDRESS_PATH), """{"token":"${"a".repeat(9_000)}"}"""))
        assertEquals(emptyList<Any>(), stored)
    }

    @Test fun anEmptyAddressTakesItBack() {
        assertEquals(200, post(peer.connection(PUSH_ADDRESS_PATH), "{}"))
        assertEquals(listOf("iphone" to PushAddress()), stored)
    }
}
