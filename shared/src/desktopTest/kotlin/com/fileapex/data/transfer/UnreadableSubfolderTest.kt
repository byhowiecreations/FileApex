package com.fileapex.data.transfer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.domain.model.ClipboardPayload
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.network.FileApexClient
import com.fileapex.network.FileApexServer
import com.fileapex.network.PinnedPeerFixture
import com.fileapex.util.TestPorts
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A subfolder that cannot be listed is reported: a copy with files missing never counts as complete, and what can be read still arrives. */
class UnreadableSubfolderTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var peer: PinnedPeerFixture
    private lateinit var album: File
    private lateinit var locked: File
    private lateinit var dest: File
    private val service = FileTransferService(client = FileApexClient(localDeviceId = { "self-test" }))
    private val loopbackRoutePort = TestPorts.next()

    @Before fun start() {
        TransferActivityGuard.reset()
        val home = tmp.newFolder("home")
        dest = tmp.newFolder("dest")
        album = File(home, "Album").apply { mkdirs() }
        File(album, "a.txt").writeText("a")
        locked = File(album, "locked").apply { mkdirs() }
        File(locked, "b.txt").writeText("b")
        locked.setReadable(false)
        assumeFalse("the account running this ignores folder permissions", locked.list() != null)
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

    @After fun stop() {
        locked.setReadable(true)
        TransferClipboard.clear()
        TransferActivityGuard.reset()
        if (::peer.isInitialized) {
            IrohBridgePorts.remove(loopbackRoutePort)
            peer.stop()
        }
    }

    private fun copyAlbum(local: Boolean) = TransferClipboard.copy(
        ClipboardPayload(
            "fx-server", "Server", "127.0.0.1", if (local) 0 else peer.httpPort, album.path, album.name, 0L,
            "inode/directory", isDirectory = true, isLocalSource = local
        )
    )

    private fun failure(block: suspend () -> Unit): Throwable? = runCatching { runBlocking { block() } }.exceptionOrNull()

    @Test fun aFolderDownloadReportsTheSubfolderItCouldNotList() {
        val item = RemoteFileItem("Album", album.path, 0L, 0L, true, "inode/directory")
        val error = failure { service.downloadRemoteToDownloads("127.0.0.1", peer.httpPort, listOf(item), dest.path) }
        assertTrue("reported: $error", error?.message.orEmpty().contains("locked"))
        assertEquals("a", File(dest, "Album/a.txt").readText())
    }

    @Test fun aPasteFromAnotherDeviceReportsIt() {
        copyAlbum(local = false)
        val error = failure { service.pasteIntoLocal(dest.path, emptyMap()) { } }
        assertTrue("reported: $error", error?.message.orEmpty().contains("locked"))
        assertEquals("a", File(dest, "Album/a.txt").readText())
    }

    @Test fun aPasteOnThisDeviceReportsIt() {
        copyAlbum(local = true)
        val error = failure { service.pasteIntoLocal(dest.path, emptyMap()) { } }
        assertTrue("reported: $error", error?.message.orEmpty().contains("locked"))
    }

    @Test fun replaceKeepsTheOldFolderWhenTheNewOneIsIncomplete() {
        File(dest, "Album").mkdirs()
        File(dest, "Album/old.txt").writeText("old")
        copyAlbum(local = false)
        val trashed = mutableListOf<String>()
        failure { service.pasteIntoLocal(dest.path, mapOf("Album" to NameConflictChoice.Replace)) { trashed += it } }
        assertEquals(emptyList<String>(), trashed)
        assertEquals("old", File(dest, "Album/old.txt").readText())
        assertFalse(File(dest, "Album/a.txt").exists())
    }
}
