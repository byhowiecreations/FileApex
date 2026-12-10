package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** When the revocation lookup itself fails the caller is turned away, not waved through, and is not told it was removed. */
class RevocationGateFailsClosedTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var root: File
    private var lookupFails = true
    private val lookups = mutableListOf<String>()

    @Before
    fun start() {
        root = File(System.getProperty("java.io.tmpdir"), "fileapex-revgate-" + System.nanoTime()).also { it.mkdirs() }
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = root.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" },
                isDeviceRevoked = { id, _ ->
                    lookups += id
                    if (lookupFails) error("database unavailable")
                    false
                },
                onLog = { _, _ -> }
            )
        }.also { it.start() }
    }

    @After
    fun stop() {
        peer.stop()
        root.deleteRecursively()
    }

    private fun get(path: String): Pair<Int, String> {
        val connection = peer.connection(path)
        return try {
            val code = connection.responseCode
            code to (if (code in 200..299) connection.inputStream else connection.errorStream)?.readBytes()?.decodeToString().orEmpty()
        } finally { connection.disconnect() }
    }

    @Test
    fun aFailedLookupAnswers503NotRevokedAndNotOk() {
        val (code, body) = get("/api/v1/files/list?path=" + java.net.URLEncoder.encode(root.absolutePath, "UTF-8"))
        assertEquals(503, code)
        assertEquals("revocation_check_failed", body)
        assertTrue(lookups.isNotEmpty())
    }

    @Test
    fun aWorkingLookupStillLetsAMemberThrough() {
        lookupFails = false
        val (code, _) = get("/api/v1/files/list?path=" + java.net.URLEncoder.encode(root.absolutePath, "UTF-8"))
        assertEquals(200, code)
    }
}
