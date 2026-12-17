package com.fileapex.presentation.explorer

import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.browse.BrowserCoordinator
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Moves ask about clashing names, Replace never loses the old item before the new one is in, and a move can be undone. */
class ExplorerMoveConflictTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun item(file: File) = RemoteFileItem(file.name, file.path, file.length(), 0, file.isDirectory, "text/plain")

    private fun mutations(root: File, state: MutableStateFlow<ExplorerUiState>, trashed: MutableList<String>, refreshed: MutableList<Unit>): ExplorerMutationActions {
        val target = BrowseTarget.Local("local", "This device", root.path)
        val browser = BrowserCoordinator(target, FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })))
        return ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), target, browser, root.path, null,
            { refreshed += Unit },
            { (state.value.contentDirectories + state.value.contentFiles).filter { it.id in state.value.selectedFileIds } },
            trashLocal = { paths -> paths.forEach { trashed += it; File(it).deleteRecursively() }; true },
            replaceTrash = { paths -> paths.forEach { trashed += it; File(it).deleteRecursively() } }
        )
    }

    private fun waitFor(condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!condition()) kotlinx.coroutines.delay(10) }
    }

    @Test fun replaceSwapsTheNewItemInAndTrashesTheOld() {
        val root = tmp.newFolder("root")
        val src = File(root, "a.txt").apply { writeText("new") }
        val dest = File(root, "Dest").apply { mkdirs() }
        val old = File(dest, "a.txt").apply { writeText("old") }
        val state = MutableStateFlow(ExplorerUiState(currentPath = root.path, contentFiles = listOf(item(src))))
        val trashed = mutableListOf<String>()
        val refreshed = mutableListOf<Unit>()
        val actions = mutations(root, state, trashed, refreshed)

        actions.moveItem(item(src), dest.path)
        waitFor { actions.conflicts.ask.value != null }
        assertEquals("a.txt", actions.conflicts.ask.value?.name)
        actions.conflicts.answer(NameConflictChoice.Replace, applyToAll = false)
        waitFor { refreshed.isNotEmpty() }

        assertEquals("new", old.readText())
        assertEquals(listOf(old.path), trashed)
        assertFalse(src.exists())
        assertFalse(File(dest, "a (1).txt").exists())
    }

    @Test fun skipLeavesBothWhereTheyWere() {
        val root = tmp.newFolder("root")
        val src = File(root, "a.txt").apply { writeText("new") }
        val dest = File(root, "Dest").apply { mkdirs() }
        File(dest, "a.txt").writeText("old")
        val state = MutableStateFlow(ExplorerUiState(currentPath = root.path))
        val trashed = mutableListOf<String>()
        val refreshed = mutableListOf<Unit>()
        val actions = mutations(root, state, trashed, refreshed)

        actions.moveItem(item(src), dest.path)
        waitFor { actions.conflicts.ask.value != null }
        actions.conflicts.answer(NameConflictChoice.Skip, applyToAll = false)
        waitFor { refreshed.isNotEmpty() }

        assertEquals("new", src.readText())
        assertEquals("old", File(dest, "a.txt").readText())
        assertTrue(trashed.isEmpty())
        assertNull(state.value.undoableMove)
    }

    @Test fun aMoveCanBeUndone() {
        val root = tmp.newFolder("root")
        val src = File(root, "a.txt").apply { writeText("x") }
        val dest = File(root, "Dest").apply { mkdirs() }
        val state = MutableStateFlow(ExplorerUiState(currentPath = root.path))
        val refreshed = mutableListOf<Unit>()
        val actions = mutations(root, state, mutableListOf(), refreshed)

        actions.moveItem(item(src), dest.path)
        waitFor { refreshed.isNotEmpty() }
        val undo = state.value.undoableMove
        assertNotNull(undo)
        assertTrue(File(dest, "a.txt").exists())

        actions.undoMove(undo!!)
        waitFor { refreshed.size == 2 }
        assertEquals("x", src.readText())
        assertFalse(File(dest, "a.txt").exists())
        assertNull(state.value.undoableMove)
    }

    @Test fun aNewFolderAppearsAndClashingNamesAreReported() {
        val root = tmp.newFolder("root")
        val state = MutableStateFlow(ExplorerUiState(currentPath = root.path))
        val refreshed = mutableListOf<Unit>()
        val actions = mutations(root, state, mutableListOf(), refreshed)

        actions.createFolder("Trips")
        waitFor { refreshed.isNotEmpty() }
        assertTrue(File(root, "Trips").isDirectory)

        actions.createFolder("Trips")
        waitFor { state.value.errorMessage != null }
        assertEquals(1, refreshed.size)
    }

    @Test fun pastingACutSetMovesItHereOnceAndCanBeUndone() {
        val root = tmp.newFolder("root")
        val from = File(root, "From").apply { mkdirs() }
        val src = File(from, "a.txt").apply { writeText("a") }
        val state = MutableStateFlow(ExplorerUiState(currentPath = root.path))
        val refreshed = mutableListOf<Unit>()
        val actions = mutations(root, state, mutableListOf(), refreshed)
        com.fileapex.data.clipboard.TransferClipboard.cutAll(
            listOf(com.fileapex.domain.model.ClipboardPayload("self", "Mac", "", 0, src.path, "a.txt", 1, "text/plain", true, false))
        )

        actions.pasteCut()
        waitFor { refreshed.isNotEmpty() }

        assertFalse(src.exists())
        assertEquals("a", File(root, "a.txt").readText())
        assertFalse(com.fileapex.data.clipboard.TransferClipboard.hasContent())
        assertNotNull(state.value.undoableMove)
    }
}
