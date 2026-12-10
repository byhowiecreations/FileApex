package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerVersionGateTest {
    private var peer: PinnedPeerFixture? = null

    @After
    fun stop() {
        peer?.stop()
    }

    private fun start(version: String) {
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = System.getProperty("java.io.tmpdir"), sharePort = port) },
                isRosterMember = { it == "self-test" },
                peerAppVersion = { version }
            )
        }.also { it.start() }
    }

    private fun status(path: String): Pair<Int, String> {
        val connection = peer!!.connection(path)
        return try {
            val code = connection.responseCode
            code to (if (code in 200..299) connection.inputStream else connection.errorStream)?.readBytes()?.decodeToString().orEmpty()
        } finally { connection.disconnect() }
    }

    @Test
    fun builtBeforePostQuantumOnlyRequiresAnUpdate() {
        assertTrue(PeerVersionGate.requiresUpdate("0.22.0"))
        assertTrue(PeerVersionGate.requiresUpdate("v0.21.15"))
        assertFalse(PeerVersionGate.requiresUpdate("0.22.1"))
        assertFalse(PeerVersionGate.requiresUpdate("0.23.0"))
        assertFalse(PeerVersionGate.requiresUpdate(""))
        assertFalse(PeerVersionGate.requiresUpdate("docker"))
    }

    @Test
    fun anAuthenticatedPeerOnAnOlderBuildIsToldToUpdateOnPeerRoutes() {
        start("0.22.0")
        assertEquals(426 to "peer_update_required", status("/api/v1/files/list?path=/&from=self-test"))
    }

    @Test
    fun anAuthenticatedPeerOnTheCurrentBuildIsServed() {
        start("0.22.1")
        assertTrue(status("/api/v1/files/list?path=/&from=self-test").first != 426)
    }

    @Test
    fun openRoutesStayReachableForAnOlderPeerSoItCanLearnItsVersionAndPair() {
        start("0.22.0")
        assertEquals(200, status("/api/v1/health").first)
    }
}
