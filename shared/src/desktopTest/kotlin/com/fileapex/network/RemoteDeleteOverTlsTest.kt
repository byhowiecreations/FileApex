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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * A delete sent to a device whose trash cannot take the item: the first request deletes nothing, the second with the
 * permanent flag does. Runs only where trash is known to fail (FILEAPEX_TEST_TRASH_UNAVAILABLE=1, such as /tmp on a Linux
 * box with gio), so it never moves test files into a real Trash.
 */
class RemoteDeleteOverTlsTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var home: File
    private val client = FileApexClient(localDeviceId = { "self-test" })
    private val loopbackRoutePort = TestPorts.next()

    @Before
    fun start() {
        assumeTrue(System.getenv("FILEAPEX_TEST_TRASH_UNAVAILABLE") == "1")
        home = Files.createTempDirectory("fileapex-delete").toFile()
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
        if (!::peer.isInitialized) return
        IrohBridgePorts.remove(loopbackRoutePort)
        peer.stop()
        home.deleteRecursively()
    }

    private fun names() = runBlocking { client.listFiles("127.0.0.1", peer.httpPort, home.absolutePath).map { it.name }.sorted() }

    @Test
    fun aPlainDeleteDeletesNothingWhenTheTrashFailsAndThePermanentOneDoes() {
        val file = File(home, "a.txt").also { it.writeText("x") }
        assertEquals(listOf("a.txt"), names())
        try {
            runBlocking { client.deleteRemote("127.0.0.1", peer.httpPort, file.absolutePath) }
            fail("expected the other device to say its trash is unavailable")
        } catch (expected: RemoteTrashUnavailableException) {
            assertTrue(file.exists())
        }
        runBlocking { client.deleteRemote("127.0.0.1", peer.httpPort, file.absolutePath, permanent = true) }
        assertFalse(file.exists())
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun aPermanentDeleteOfAFolderRemovesItWithItsContents() {
        File(home, "dir/inner").mkdirs()
        File(home, "dir/inner/f.txt").writeText("x")
        runBlocking { client.deleteRemote("127.0.0.1", peer.httpPort, File(home, "dir").absolutePath, permanent = true) }
        assertFalse(File(home, "dir").exists())
    }

    @Test
    fun aPathOutsideTheSharedFolderIsNeverDeleted() {
        val outside = Files.createTempDirectory("fileapex-outside").toFile()
        try {
            val secret = File(outside, "secret.txt").also { it.writeText("s") }
            try {
                runBlocking { client.deleteRemote("127.0.0.1", peer.httpPort, secret.absolutePath, permanent = true) }
                fail("expected a refusal")
            } catch (expected: IllegalStateException) {
                assertTrue(secret.exists())
            }
        } finally {
            outside.deleteRecursively()
        }
    }
}
