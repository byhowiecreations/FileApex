package com.fileapex.presentation.explorer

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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The selection bar's Delete sends every ticked item to the trash in one go, then leaves selection mode. */
class ExplorerDeleteSelectedTest {
    private val target = BrowseTarget.Local("local", "This device", "/d")
    private val docs = RemoteFileItem("Docs", "/d/Docs", 0, 0, true, "")
    private val a = RemoteFileItem("a.txt", "/d/a.txt", 1, 0, false, "text/plain")
    private val b = RemoteFileItem("b.png", "/d/b.png", 1, 0, false, "image/png")

    private fun mutations(
        state: MutableStateFlow<ExplorerUiState>,
        trashed: MutableList<List<String>>,
        refreshed: MutableList<Unit>
    ): ExplorerMutationActions {
        val browser = BrowserCoordinator(target, FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })))
        return ExplorerMutationActions(
            state,
            CoroutineScope(Job() + Dispatchers.Unconfined),
            target,
            browser,
            "/d",
            null,
            { refreshed += Unit },
            {
                val ids = state.value.selectedFileIds
                (state.value.contentDirectories + state.value.contentFiles).filter { it.id in ids }
            },
            trashLocal = { paths -> trashed += paths; true }
        )
    }

    private fun waitFor(condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!condition()) kotlinx.coroutines.delay(10) }
    }

    @Test fun deletingTheSelectionTrashesEveryTickedItemTogether() {
        val state = MutableStateFlow(
            ExplorerUiState(
                currentPath = "/d", panePath = "/d",
                contentDirectories = listOf(docs), contentFiles = listOf(a, b),
                isSelectionMode = true, selectedFileIds = setOf(docs.id, b.id)
            )
        )
        val trashed = mutableListOf<List<String>>()
        val refreshed = mutableListOf<Unit>()
        mutations(state, trashed, refreshed).deleteSelected()
        waitFor { refreshed.isNotEmpty() }

        assertEquals(listOf(listOf("/d/Docs", "/d/b.png")), trashed)
        assertTrue(state.value.selectedFileIds.isEmpty())
        assertEquals(com.fileapex.i18n.AppI18n.t("moved_to_trash"), state.value.statusMessage)
        assertEquals(1, refreshed.size)
    }

    @Test fun deletingWithNothingTickedDoesNothing() {
        val state = MutableStateFlow(
            ExplorerUiState(contentFiles = listOf(a, b), isSelectionMode = true, selectedFileIds = emptySet())
        )
        val trashed = mutableListOf<List<String>>()
        mutations(state, trashed, mutableListOf()).deleteSelected()
        assertTrue(trashed.isEmpty())
        assertTrue(state.value.isSelectionMode)
        assertFalse(state.value.contentFiles.isEmpty())
    }
}
