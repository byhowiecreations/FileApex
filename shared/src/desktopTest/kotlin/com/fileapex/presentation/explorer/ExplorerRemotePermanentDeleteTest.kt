package com.fileapex.presentation.explorer

import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.browse.BrowserCoordinator
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.network.FileApexClient
import com.fileapex.network.RemoteTrashUnavailableException
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The other device could not trash an item: the user is asked, and only a yes sends the permanent delete. */
class ExplorerRemotePermanentDeleteTest {
    private val target = BrowseTarget.Remote("peer", "Peer", "10.0.0.5", 4000, "/d")
    private val a = RemoteFileItem("a.txt", "/d/a.txt", 1, 0, false, "text/plain")
    private val b = RemoteFileItem("b.png", "/d/b.png", 1, 0, false, "image/png")

    private class Rig(val state: MutableStateFlow<ExplorerUiState>, val calls: MutableList<Pair<String, Boolean>>) {
        lateinit var mutations: ExplorerMutationActions
    }

    private fun rig(noTrashFor: Set<String> = setOf("/d/a.txt", "/d/b.png")): Rig {
        val state = MutableStateFlow(
            ExplorerUiState(currentPath = "/d", panePath = "/d", contentFiles = listOf(a, b), isSelectionMode = true, selectedFileIds = setOf(a.id, b.id))
        )
        val calls = mutableListOf<Pair<String, Boolean>>()
        val rig = Rig(state, calls)
        val browser = BrowserCoordinator(target, FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })))
        rig.mutations = ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), target, browser, "/d", null, {},
            { state.value.contentFiles.filter { it.id in state.value.selectedFileIds } },
            remoteCalls = RemoteFileCalls(
                delete = { _, path, permanent ->
                    calls += path to permanent
                    if (!permanent && path in noTrashFor) throw RemoteTrashUnavailableException("no trash on the other device")
                    null
                }
            )
        )
        return rig
    }

    private fun waitFor(condition: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!condition()) kotlinx.coroutines.delay(10) } }

    @Test fun aTrashRefusalAsksInsteadOfShowingAnError() {
        val rig = rig()
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        val offer = rig.state.value.permanentDeleteOffer!!
        assertEquals(listOf("/d/a.txt", "/d/b.png"), offer.paths)
        assertNull(rig.state.value.errorMessage)
        assertEquals(listOf("/d/a.txt" to false), rig.calls)
    }

    @Test fun onlyAYesSendsThePermanentFlag() {
        val rig = rig()
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        rig.mutations.deletePermanently()
        waitFor { rig.calls.size >= 3 }
        assertEquals(listOf("/d/a.txt" to false, "/d/a.txt" to true, "/d/b.png" to true), rig.calls)
    }

    @Test fun decliningSendsNothingMore() {
        val rig = rig()
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        rig.mutations.dismissPermanentDeleteOffer()
        assertEquals(1, rig.calls.size)
        assertTrue(rig.calls.none { it.second })
    }

    @Test fun itemsAlreadyDeletedAreNotOfferedAgain() {
        val rig = rig(noTrashFor = setOf("/d/b.png"))
        rig.mutations.deleteSelected()
        waitFor { rig.state.value.permanentDeleteOffer != null }
        assertEquals(listOf("/d/b.png"), rig.state.value.permanentDeleteOffer!!.paths)
        assertEquals(listOf("/d/a.txt" to false, "/d/b.png" to false), rig.calls)
    }
}
