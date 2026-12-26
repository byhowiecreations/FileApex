package com.fileapex.network

import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.platform.TrashUndo
import com.fileapex.util.TestPorts
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** New folder, rename and move through the production client and a real server over pinned TLS, with the listing asked for in between. */
class RemoteFileManageOverTlsTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var home: File
    private val trash = Files.createTempDirectory("fileapex-trash").toFile()
    private val client = FileApexClient(localDeviceId = { "self-test" })
    private val loopbackRoutePort = TestPorts.next()

    @Before
    fun start() {
        home = Files.createTempDirectory("fileapex-manage").toFile()
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "fx-server", deviceName = "Server", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" }
            ).apply { remoteTrash = RemoteTrash(trash = { paths -> paths.forEach { File(it).renameTo(File(trash, File(it).name)) } }, prepareUndo = ::undoFromTrash) }
        }.also { it.start() }
        IrohBridgePorts.add(loopbackRoutePort)
    }

    @After
    fun stop() {
        IrohBridgePorts.remove(loopbackRoutePort)
        peer.stop()
        home.deleteRecursively()
        trash.deleteRecursively()
    }

    private fun undoFromTrash(paths: List<String>): () -> TrashUndo? = { TrashUndo { paths.forEach { File(trash, File(it).name).renameTo(File(it)) } } }

    private fun names(folder: File) = runBlocking { client.listFiles("127.0.0.1", peer.httpPort, folder.absolutePath).map { it.name }.sorted() }

    private fun failsWith(block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("expected the request to be refused")
        } catch (expected: IllegalStateException) {
            return
        }
    }

    @Test fun aNewFolderShowsInTheNextListingEvenWhenTheFolderWasJustListed() {
        assertEquals(emptyList<String>(), names(home))
        runBlocking { client.createDirectory("127.0.0.1", peer.httpPort, File(home, "Photos").absolutePath) }
        assertEquals(listOf("Photos"), names(home))
    }

    @Test fun aRenameShowsInTheNextListing() {
        File(home, "a.txt").writeText("x")
        assertEquals(listOf("a.txt"), names(home))
        runBlocking { client.renameRemote("127.0.0.1", peer.httpPort, File(home, "a.txt").absolutePath, "b.txt") }
        assertEquals(listOf("b.txt"), names(home))
    }

    @Test fun aMoveShowsInBothFoldersAtOnce() {
        File(home, "from").mkdirs()
        File(home, "to").mkdirs()
        File(home, "from/a.txt").writeText("x")
        assertEquals(listOf("a.txt"), names(File(home, "from")))
        assertEquals(emptyList<String>(), names(File(home, "to")))
        runBlocking { client.moveRemote("127.0.0.1", peer.httpPort, File(home, "from/a.txt").absolutePath, File(home, "to").absolutePath) }
        assertEquals(emptyList<String>(), names(File(home, "from")))
        assertEquals(listOf("a.txt"), names(File(home, "to")))
    }

    @Test fun aDeletedFileComesBackOnceAndOnlyWithItsToken() {
        val file = File(home, "a.txt").apply { writeText("mine") }
        val token = runBlocking { client.deleteRemote("127.0.0.1", peer.httpPort, file.absolutePath) }
        assertEquals(emptyList<String>(), names(home))
        failsWith { client.restoreRemote("127.0.0.1", peer.httpPort, "guess") }
        runBlocking { client.restoreRemote("127.0.0.1", peer.httpPort, token!!) }
        assertEquals("mine", file.readText())
        assertEquals("the listing is fresh", listOf("a.txt"), names(home))
        failsWith { client.restoreRemote("127.0.0.1", peer.httpPort, token!!) }
    }

    @Test fun aNameThatIsTakenIsRefusedAndNothingIsOverwritten() {
        File(home, "a.txt").writeText("one")
        File(home, "b.txt").writeText("two")
        failsWith { client.renameRemote("127.0.0.1", peer.httpPort, File(home, "a.txt").absolutePath, "b.txt") }
        assertEquals("one", File(home, "a.txt").readText())
        assertEquals("two", File(home, "b.txt").readText())
    }

    @Test fun aNameThatLeavesTheFolderIsRefused() {
        File(home, "a.txt").writeText("x")
        failsWith { client.renameRemote("127.0.0.1", peer.httpPort, File(home, "a.txt").absolutePath, "../escape.txt") }
        assertTrue(File(home, "a.txt").exists())
        assertFalse(File(home.parentFile, "escape.txt").exists())
    }

    @Test fun pathsOutsideTheSharedFolderAreRefused() {
        val outside = Files.createTempDirectory("fileapex-outside").toFile()
        try {
            File(outside, "secret.txt").writeText("s")
            failsWith { client.renameRemote("127.0.0.1", peer.httpPort, File(outside, "secret.txt").absolutePath, "x.txt") }
            File(home, "a.txt").writeText("x")
            failsWith { client.moveRemote("127.0.0.1", peer.httpPort, File(home, "a.txt").absolutePath, outside.absolutePath) }
            assertTrue(File(outside, "secret.txt").exists())
            assertTrue(File(home, "a.txt").exists())
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test fun aFolderCannotBeMovedIntoItself() {
        File(home, "dir/inner").mkdirs()
        failsWith { client.moveRemote("127.0.0.1", peer.httpPort, File(home, "dir").absolutePath, File(home, "dir/inner").absolutePath) }
        assertTrue(File(home, "dir/inner").isDirectory)
    }

    @Test fun keepBothMovesUnderANumberedNameAndBothListingsAreFresh() {
        File(home, "from").mkdirs()
        File(home, "to").mkdirs()
        File(home, "from/a.txt").writeText("one")
        File(home, "to/a.txt").writeText("two")
        assertEquals(listOf("a.txt"), names(File(home, "to")))
        runBlocking {
            client.moveRemote("127.0.0.1", peer.httpPort, File(home, "from/a.txt").absolutePath, File(home, "to").absolutePath, NameConflictChoice.KeepBoth)
        }
        assertEquals(listOf("a (1).txt", "a.txt"), names(File(home, "to")))
        assertEquals("two", File(home, "to/a.txt").readText())
        assertEquals("one", File(home, "to/a (1).txt").readText())
        assertEquals(emptyList<String>(), names(File(home, "from")))
    }

    @Test fun aClashWithNoChoiceIsStillRefused() {
        File(home, "to").mkdirs()
        File(home, "a.txt").writeText("one")
        File(home, "to/a.txt").writeText("two")
        failsWith { client.moveRemote("127.0.0.1", peer.httpPort, File(home, "a.txt").absolutePath, File(home, "to").absolutePath) }
        assertEquals("one", File(home, "a.txt").readText())
        assertEquals("two", File(home, "to/a.txt").readText())
    }
}
