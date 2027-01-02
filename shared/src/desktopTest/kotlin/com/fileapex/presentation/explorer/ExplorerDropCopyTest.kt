package com.fileapex.presentation.explorer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.browse.BrowserCoordinator
import com.fileapex.network.FileApexClient
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Files dragged out of Drop Files in Copy mode onto a folder in the app are copied; other drops keep moving. */
class ExplorerDropCopyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val service = FileTransferService(client = FileApexClient(localDeviceId = { "self-test" }))
    private val refreshed = mutableListOf<Unit>()
    private val state = MutableStateFlow(ExplorerUiState())

    private fun actions(root: File): ExplorerMutationActions {
        val target = BrowseTarget.Local("local", "This device", root.path)
        return ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), target, BrowserCoordinator(target, service), root.path, null,
            { refreshed += Unit }, { emptyList() },
            replaceTrash = { paths -> paths.forEach { File(it).deleteRecursively() } },
            copyLocal = { paths, folder, choices -> service.copyLocalInto(paths, folder, choices) { old -> old.forEach { File(it).deleteRecursively() } } }
        )
    }

    private fun waitFor(condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!condition()) kotlinx.coroutines.delay(10) }
    }

    @Test fun aCopyDropLeavesTheOriginalsAndTheClipboardAlone() {
        val root = tmp.newFolder("root")
        val file = File(root, "a.txt").apply { writeText("a") }
        val folder = File(root, "Album/inner").apply { mkdirs() }.parentFile
        File(folder, "inner/b.txt").writeText("b")
        val dest = File(root, "Dest").apply { mkdirs() }

        actions(root).importDropped(listOf(file.path, folder.path), dest.path, copy = true)
        waitFor { refreshed.isNotEmpty() }

        assertEquals("a", file.readText())
        assertEquals("a", File(dest, "a.txt").readText())
        assertTrue(File(folder, "inner/b.txt").exists())
        assertEquals("b", File(dest, "Album/inner/b.txt").readText())
        assertTrue(TransferClipboard.peekAll().isEmpty())
    }

    @Test fun aCopyDropAsksAboutATakenName() {
        val root = tmp.newFolder("root")
        val file = File(root, "a.txt").apply { writeText("new") }
        val dest = File(root, "Dest").apply { mkdirs() }
        File(dest, "a.txt").writeText("old")
        val actions = actions(root)

        actions.importDropped(listOf(file.path), dest.path, copy = true)
        waitFor { actions.conflicts.ask.value != null }
        actions.conflicts.answer(NameConflictChoice.Replace, applyToAll = false)
        waitFor { refreshed.isNotEmpty() }

        assertEquals("new", File(dest, "a.txt").readText())
        assertEquals("new", file.readText())
    }

    @Test fun aCopyDropOnItsOwnFolderDoesNothing() {
        val root = tmp.newFolder("root")
        val file = File(root, "a.txt").apply { writeText("a") }
        actions(root).importDropped(listOf(file.path), root.path, copy = true)
        waitFor { refreshed.isNotEmpty() }
        assertEquals(listOf("a.txt"), root.list()?.toList())
    }

    @Test fun anyOtherDropStillMoves() {
        val root = tmp.newFolder("root")
        val file = File(root, "a.txt").apply { writeText("a") }
        val dest = File(root, "Dest").apply { mkdirs() }
        actions(root).importDropped(listOf(file.path), dest.path)
        waitFor { File(dest, "a.txt").exists() && refreshed.isNotEmpty() }
        assertFalse(file.exists())
    }

    @Test fun aDropWhereTheFilesAlreadyAreKeepsTheSelection() {
        val root = tmp.newFolder("root")
        val files = listOf("a.txt", "b.txt").map { File(root, it).apply { writeText(it) }.path }
        state.value = ExplorerUiState(isSelectionMode = true, selectedFileIds = files.toSet())
        actions(root).importDropped(files, root.path)
        waitFor { refreshed.isNotEmpty() }
        assertTrue(state.value.isSelectionMode)
        assertEquals(files.toSet(), state.value.selectedFileIds)
    }
}
