package com.fileapex.presentation.explorer

import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.browse.BrowserCoordinator
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferBatchResult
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
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A file dropped onto a remote pane is sent through the one send path that owns progress, cancel and the queue. */
class ExplorerDropToRemoteTest {
    @get:Rule val tmp = TemporaryFolder()

    private val remote = BrowseTarget.Remote(
        deviceId = "fx-peer", displayName = "Peer", host = "10.0.0.9", port = 8443, rootPath = "/"
    )

    private class Sent(val sources: List<MultiCopySource>, val devices: List<MultiCopyDeviceOption>)

    private fun actions(state: MutableStateFlow<ExplorerUiState>, send: suspend (List<MultiCopySource>, List<MultiCopyDeviceOption>) -> TransferBatchResult) =
        ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), remote,
            BrowserCoordinator(remote, FileTransferService(client = FileApexClient(localDeviceId = { "self-test" }))),
            "/", "fx-peer", {}, { emptyList() }, sendToDevices = send
        )

    private fun waitFor(condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!condition()) kotlinx.coroutines.delay(10) }
    }

    private fun result(allFailed: Boolean = false, summary: String = "") =
        TransferBatchResult(emptyList(), summary, allFailed, partialFailure = false)

    @Test fun droppedLocalFileGoesThroughTheSendPathToTheRemoteDevice() {
        val file = File(tmp.newFolder("src"), "big.bin").apply { writeText("data") }
        var sent: Sent? = null
        val state = MutableStateFlow(ExplorerUiState(currentPath = "/docs"))
        val a = actions(state) { s, d -> sent = Sent(s, d); result() }

        a.importDropped(listOf(file.path), "/docs")
        waitFor { sent != null }

        val got = checkNotNull(sent)
        assertEquals(listOf("big.bin"), got.sources.map { it.fileName })
        val device = got.devices.single()
        assertEquals("fx-peer", device.deviceId)
        assertEquals("/docs", device.destinationRoot)
        assertEquals(false, device.isLocal)
    }

    @Test fun aFailedDropShowsTheErrorInsteadOfNothing() {
        val file = File(tmp.newFolder("src"), "big.bin").apply { writeText("data") }
        val state = MutableStateFlow(ExplorerUiState(currentPath = "/docs"))
        val a = actions(state) { _, _ -> result(allFailed = true, summary = "Peer refused the file") }

        a.importDropped(listOf(file.path), "/docs")
        waitFor { state.value.errorMessage != null }

        assertEquals("Peer refused the file", state.value.errorMessage)
    }

    @Test fun aSuccessfulDropLeavesNoError() {
        val file = File(tmp.newFolder("src"), "big.bin").apply { writeText("data") }
        var done = false
        val state = MutableStateFlow(ExplorerUiState(currentPath = "/docs"))
        val a = actions(state) { _, _ -> done = true; result() }

        a.importDropped(listOf(file.path), "/docs")
        waitFor { done }

        assertNull(state.value.errorMessage)
    }
}
