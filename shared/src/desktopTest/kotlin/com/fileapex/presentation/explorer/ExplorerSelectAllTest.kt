package com.fileapex.presentation.explorer

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.preview.FilePreviewManager
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Select all and invert work on what the list shows, so a filter limits them to the matching items. */
class ExplorerSelectAllTest {
    private val docs = RemoteFileItem("Docs", "/d/Docs", 0, 0, true, "")
    private val a = RemoteFileItem("a.txt", "/d/a.txt", 1, 0, false, "text/plain")
    private val b = RemoteFileItem("b.png", "/d/b.png", 1, 0, false, "image/png")
    private val c = RemoteFileItem("c.pdf", "/d/c.pdf", 1, 0, false, "application/pdf")

    private fun actions(state: MutableStateFlow<ExplorerUiState>, remote: Boolean = false): ExplorerSelectionActions {
        val target: BrowseTarget = if (remote) {
            BrowseTarget.Remote("peer-1", "Phone", "192.168.1.50", 8080, "/")
        } else {
            BrowseTarget.Local("local", "This device", "/d")
        }
        return ExplorerSelectionActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), target, FilePreviewManager(target), remote,
            {}, {}, {}, {}, {}
        )
    }

    private fun listing() = ExplorerUiState(contentDirectories = listOf(docs), contentFiles = listOf(a, b, c))

    @Test fun selectAllTicksEveryShownItemAndEntersSelectionMode() {
        val state = MutableStateFlow(listing())
        actions(state).selectAll(listOf(docs, a, b, c))
        assertTrue(state.value.isSelectionMode)
        assertEquals(setOf(docs.id, a.id, b.id, c.id), state.value.selectedFileIds)
    }

    @Test fun selectAllUnderAFilterTicksOnlyTheMatchesAndKeepsEarlierTicks() {
        val state = MutableStateFlow(listing().copy(isSelectionMode = true, selectedFileIds = setOf(c.id)))
        actions(state).selectAll(listOf(a))
        assertEquals(setOf(a.id, c.id), state.value.selectedFileIds)
    }

    @Test fun selectAllOnARemoteDeviceAllowsDownload() {
        val state = MutableStateFlow(listing())
        actions(state, remote = true).selectAll(listOf(a, b))
        assertTrue(state.value.canDownloadSelection)
    }

    @Test fun invertTicksTheUnticked() {
        val state = MutableStateFlow(listing().copy(isSelectionMode = true, selectedFileIds = setOf(a.id)))
        actions(state).invertSelection(listOf(docs, a, b, c))
        assertEquals(setOf(docs.id, b.id, c.id), state.value.selectedFileIds)
        assertTrue(state.value.isSelectionMode)
    }

    @Test fun invertLeavesTicksOutsideTheShownItemsAlone() {
        val state = MutableStateFlow(listing().copy(isSelectionMode = true, selectedFileIds = setOf(a.id, c.id)))
        actions(state).invertSelection(listOf(a, b))
        assertEquals(setOf(b.id, c.id), state.value.selectedFileIds)
    }

    @Test fun invertingEverythingAwayStaysInSelectionModeWithNothingTicked() {
        val state = MutableStateFlow(listing().copy(isSelectionMode = true, selectedFileIds = setOf(a.id, b.id)))
        actions(state).invertSelection(listOf(a, b))
        assertTrue(state.value.isSelectionMode)
        assertTrue(state.value.selectedFileIds.isEmpty())
        assertFalse(state.value.canDownloadSelection)
    }
}
