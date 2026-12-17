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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the trash cannot take an item the user is asked, and only a yes deletes it for good. */
class ExplorerPermanentDeleteTest {
    private val target = BrowseTarget.Local("local", "This device", "/d")
    private val a = RemoteFileItem("a.txt", "/d/a.txt", 1, 0, false, "text/plain")
    private val b = RemoteFileItem("b.png", "/d/b.png", 1, 0, false, "image/png")

    private class Rig(val state: MutableStateFlow<ExplorerUiState>, val mutations: ExplorerMutationActions) {
        val deleted = mutableListOf<List<String>>()
        val refreshed = mutableListOf<Unit>()
    }

    private fun rig(trashFails: Boolean = true, permanentFails: Boolean = false): Rig {
        val state = MutableStateFlow(
            ExplorerUiState(currentPath = "/d", panePath = "/d", contentFiles = listOf(a, b), isSelectionMode = true, selectedFileIds = setOf(a.id, b.id))
        )
        val browser = BrowserCoordinator(target, FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })))
        lateinit var rig: Rig
        val mutations = ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), target, browser, "/d", null,
            { rig.refreshed += Unit },
            { state.value.contentFiles.filter { it.id in state.value.selectedFileIds } },
            trashLocal = { if (trashFails) error("no trash here") else true },
            permanentDelete = { paths -> if (permanentFails) error("locked") else rig.deleted += paths }
        )
        rig = Rig(state, mutations)
        return rig
    }

    private fun waitFor(condition: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!condition()) kotlinx.coroutines.delay(10) } }

    @Test fun aTrashFailureAsksInsteadOfShowingAnError() {
        val rig = rig()
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        val offer = rig.state.value.permanentDeleteOffer!!
        assertEquals(listOf("/d/a.txt", "/d/b.png"), offer.paths)
        assertEquals(listOf("a.txt", "b.png"), offer.names)
        assertTrue(offer.reason.isNotBlank())
        assertNull(rig.state.value.errorMessage)
        assertTrue(rig.deleted.isEmpty())
    }

    @Test fun sayingNoKeepsEverythingAndClosesTheQuestion() {
        val rig = rig()
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        rig.mutations.dismissPermanentDeleteOffer()
        assertNull(rig.state.value.permanentDeleteOffer)
        assertTrue(rig.deleted.isEmpty())
        assertEquals(2, rig.state.value.contentFiles.size)
    }

    @Test fun sayingYesDeletesThemAndTheListReloads() {
        val rig = rig()
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        rig.mutations.deletePermanently()
        waitFor { rig.refreshed.isNotEmpty() }
        assertEquals(listOf(listOf("/d/a.txt", "/d/b.png")), rig.deleted)
        assertNull(rig.state.value.permanentDeleteOffer)
        assertEquals(1, rig.refreshed.size)
        assertTrue(rig.state.value.selectedFileIds.isEmpty())
        assertEquals(com.fileapex.i18n.AppI18n.t("deleted_permanently"), rig.state.value.statusMessage)
    }

    @Test fun aFailureWhileDeletingForGoodIsShownAndNothingIsClaimed() {
        val rig = rig(permanentFails = true)
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        rig.mutations.deletePermanently()
        waitFor { rig.state.value.errorMessage != null }
        assertNull(rig.state.value.permanentDeleteOffer)
        assertEquals(2, rig.state.value.contentFiles.size)
        assertNotNull(rig.state.value.errorMessage)
    }

    @Test fun whenTheTrashWorksNoQuestionIsAsked() {
        val rig = rig(trashFails = false)
        rig.mutations.deleteSelected()
        waitFor { rig.refreshed.isNotEmpty() }
        assertNull(rig.state.value.permanentDeleteOffer)
    }
}
