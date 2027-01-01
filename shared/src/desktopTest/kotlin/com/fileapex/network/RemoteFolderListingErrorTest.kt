package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.util.TestPorts
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** A folder the other device cannot list fails with an error that carries neither its address nor the path. */
class RemoteFolderListingErrorTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var home: File
    private val client = FileApexClient(localDeviceId = { "self-test" })
    private val loopbackRoutePort = TestPorts.next()

    @Before
    fun start() {
        home = Files.createTempDirectory("fileapex-list-error").toFile()
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "fx-server", deviceName = "Server", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" }
            )
        }.also { it.start() }
        IrohBridgePorts.add(loopbackRoutePort)
    }

    @After
    fun stop() {
        IrohBridgePorts.remove(loopbackRoutePort)
        peer.stop()
        home.deleteRecursively()
    }

    @Test
    fun aMissingFolderIsReportedByItsStatusOnly() {
        val missing = File(home, "gone").absolutePath
        try {
            runBlocking { client.listFiles("127.0.0.1", peer.httpPort, missing) }
            fail("a folder that does not exist was listed")
        } catch (expected: RemoteFolderUnavailableException) {
            assertEquals(404, expected.statusCode)
            val text = expected.message.orEmpty()
            assertFalse(text, missing in text || "127.0.0.1" in text)
        }
    }

    @Test
    fun aFolderOutsideTheSharedAreaIsReportedTheSameWay() {
        try {
            runBlocking { client.listFiles("127.0.0.1", peer.httpPort, home.parentFile.absolutePath) }
            fail("a folder outside the shared area was listed")
        } catch (expected: RemoteFolderUnavailableException) {
            assertEquals(403, expected.statusCode)
        }
    }
}
