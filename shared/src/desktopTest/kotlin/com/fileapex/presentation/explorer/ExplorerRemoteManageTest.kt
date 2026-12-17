package com.fileapex.presentation.explorer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.browse.BrowserCoordinator
import com.fileapex.domain.model.ClipboardPayload
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.network.FileApexClient
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** New folder, rename and cut-and-paste on another device go through that device's own routes, one device at a time. */
class ExplorerRemoteManageTest {
    private val target = BrowseTarget.Remote("peer", "Peer", "10.0.0.5", 4000, "/d")
    private val a = RemoteFileItem("a.txt", "/d/a.txt", 1, 0, false, "text/plain")

    private val renames = mutableListOf<Pair<String, String>>()
    private val moves = mutableListOf<Pair<String, String>>()
    private val moveChoices = mutableListOf<NameConflictChoice?>()
    private val folders = mutableListOf<String>()
    private var moveFails = false
    private val refreshed = mutableListOf<Unit>()
    private val state = MutableStateFlow(ExplorerUiState(currentPath = "/d/sub", panePath = "/d/sub", contentFiles = listOf(a)))

    @Before fun clean() = TransferClipboard.clear()

    @After fun cleanAfter() = TransferClipboard.clear()

    private val mutations: ExplorerMutationActions by lazy {
        val browser = BrowserCoordinator(target, FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })))
        ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), target, browser, "/d", "peer", { refreshed += Unit }, { listOf(a) },
            remoteCalls = RemoteFileCalls(
                rename = { _, path, name -> renames += path to name },
                move = { _, path, directory, choice -> if (moveFails) error("boom") else { moves += path to directory; moveChoices += choice } },
                createFolder = { _, path -> folders += path }
            )
        )
    }

    private fun waitFor(condition: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!condition()) kotlinx.coroutines.delay(10) } }

    private fun payload(deviceId: String, path: String) =
        ClipboardPayload(deviceId, "n", "10.0.0.5", 4000, path, path.substringAfterLast('/'), 1, "text/plain", isLocalSource = false)

    @Test fun renameIsSentToTheOtherDeviceAndRefreshes() {
        mutations.renameItem(a, "b.txt")
        waitFor { refreshed.isNotEmpty() }
        assertEquals(listOf("/d/a.txt" to "b.txt"), renames)
        assertFalse(refreshed.isEmpty())
    }

    @Test fun anUnsafeNameIsRefusedBeforeAnythingIsSent() {
        mutations.renameItem(a, "../x")
        mutations.createFolder("a/b")
        assertTrue(renames.isEmpty() && folders.isEmpty())
        assertNotNull(state.value.errorMessage)
    }

    @Test fun newFolderIsMadeInsideTheShownFolder() {
        mutations.createFolder("Photos")
        waitFor { folders.isNotEmpty() }
        assertEquals(listOf("/d/sub/Photos"), folders)
    }

    @Test fun cutItemsOfThisDevicePasteAsAMoveAndEmptyTheClipboard() {
        TransferClipboard.cutAll(listOf(payload("peer", "/d/a.txt"), payload("peer", "/d/b.txt")))
        mutations.pasteCut()
        waitFor { moves.size == 2 && !TransferClipboard.hasContent() }
        assertEquals(listOf("/d/a.txt" to "/d/sub", "/d/b.txt" to "/d/sub"), moves)
        assertFalse(TransferClipboard.hasContent())
    }

    @Test fun cutItemsOfAnotherDeviceAreNotMovedHere() {
        TransferClipboard.cutAll(listOf(payload("other", "/x/a.txt")))
        mutations.pasteCut()
        assertTrue(moves.isEmpty())
        assertNotNull(state.value.errorMessage)
        assertTrue(TransferClipboard.hasContent())
    }

    @Test fun aFailedMoveKeepsTheClipboardAndSaysWhy() {
        TransferClipboard.cutAll(listOf(payload("peer", "/d/a.txt")))
        moveFails = true
        mutations.pasteCut()
        waitFor { state.value.errorMessage != null }
        assertTrue(TransferClipboard.hasContent())
        assertNotNull(state.value.errorMessage)
        assertNull(state.value.statusMessage)
    }

    private fun cutWithAClash() {
        state.value = state.value.copy(contentFiles = listOf(RemoteFileItem("a.txt", "/d/sub/a.txt", 1, 0, false, "text/plain"), RemoteFileItem("c.txt", "/d/sub/c.txt", 1, 0, false, "text/plain")))
        TransferClipboard.cutAll(listOf(payload("peer", "/d/a.txt"), payload("peer", "/d/b.txt")))
    }

    @Test fun aClashingNameAsksBeforeAnythingIsMoved() {
        cutWithAClash()
        mutations.pasteCut()
        waitFor { mutations.conflicts.ask.value != null }
        assertEquals("a.txt", mutations.conflicts.ask.value!!.name)
        assertTrue(moves.isEmpty())
        mutations.conflicts.cancel()
        waitFor { mutations.conflicts.ask.value == null }
        assertTrue(moves.isEmpty())
        assertTrue(TransferClipboard.hasContent())
    }

    @Test fun keepBothAndReplaceAreSentWithTheMoveAndOnlyForTheClashingName() {
        cutWithAClash()
        mutations.pasteCut()
        waitFor { mutations.conflicts.ask.value != null }
        mutations.conflicts.answer(NameConflictChoice.KeepBoth, applyToAll = false)
        waitFor { moves.size == 2 && !TransferClipboard.hasContent() }
        assertEquals(listOf("/d/a.txt" to "/d/sub", "/d/b.txt" to "/d/sub"), moves)
        assertEquals(listOf<NameConflictChoice?>(NameConflictChoice.KeepBoth, null), moveChoices)
    }

    @Test fun skipLeavesTheClashingItemWhereItIs() {
        cutWithAClash()
        mutations.pasteCut()
        waitFor { mutations.conflicts.ask.value != null }
        mutations.conflicts.answer(NameConflictChoice.Skip, applyToAll = false)
        waitFor { moves.size == 1 && !TransferClipboard.hasContent() }
        assertEquals(listOf("/d/b.txt" to "/d/sub"), moves)
    }

    @Test fun replaceIsSentAsReplace() {
        cutWithAClash()
        mutations.pasteCut()
        waitFor { mutations.conflicts.ask.value != null }
        mutations.conflicts.answer(NameConflictChoice.Replace, applyToAll = true)
        waitFor { moves.size == 2 }
        assertEquals(NameConflictChoice.Replace, moveChoices.first())
    }
}
