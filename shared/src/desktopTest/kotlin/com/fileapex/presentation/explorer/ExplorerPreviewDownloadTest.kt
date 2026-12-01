package com.fileapex.presentation.explorer

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.preview.FilePreviewManager
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import com.fileapex.presentation.PreviewDownload
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerPreviewDownloadTest {
    private val target = BrowseTarget.Remote("peer", "Mac", "localhost", 8080, "/")
    private val apk = RemoteFileItem("app.apk", "/app.apk", 1_024L, 0L, false, "application/vnd.android.package-archive")
    private val other = apk.copy(absolutePath = "/another/app.apk")

    @Test
    fun progressAndCompletionBelongToTheRequestedFile() = runBlocking {
        val state = MutableStateFlow(ExplorerUiState())
        val reportBytes = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var requests = 0
        val actions = ExplorerPreviewActions(state, CoroutineScope(coroutineContext + Dispatchers.Unconfined), target, FilePreviewManager(target), { item, onProgress ->
            assertEquals(apk, item)
            requests++
            reportBytes.await()
            onProgress(512, 1_024)
            finish.await()
            listOf("/downloads/app.apk")
        }, isRemote = true)

        actions.openDownloadPrompt(apk)
        actions.downloadPreview()
        actions.downloadPreview()
        assertEquals(1, requests)
        assertEquals(PreviewDownload.Downloading(), state.value.previewDownload)

        reportBytes.complete(Unit)
        assertEquals(PreviewDownload.Downloading(50), state.value.previewDownload)

        actions.openDownloadPrompt(other)
        finish.complete(Unit)
        assertNull(state.value.previewDownload)
        assertEquals(listOf("/downloads/app.apk"), state.value.lastDownloadedPaths)

        state.value = state.value.copy(statusMessage = null, lastDownloadedPaths = emptyList())
        actions.openDownloadPrompt(apk)
        assertEquals(PreviewDownload.Downloaded, state.value.previewDownload)
        actions.downloadPreview()
        assertEquals(1, requests)
    }

    @Test
    fun failureAllowsRetryAndEmptyResultDoesNotMarkDownloaded() = runBlocking {
        val state = MutableStateFlow(ExplorerUiState())
        var requests = 0
        val actions = ExplorerPreviewActions(state, CoroutineScope(coroutineContext + Dispatchers.Unconfined), target, FilePreviewManager(target), { _, _ ->
            when (++requests) {
                1 -> throw IOException("Download interrupted")
                2 -> emptyList()
                else -> listOf("/downloads/app.apk")
            }
        }, isRemote = true)

        actions.openDownloadPrompt(apk)
        repeat(2) {
            actions.downloadPreview()
            assertTrue(state.value.previewDownload is PreviewDownload.Failed)
            assertTrue(state.value.lastDownloadedPaths.isEmpty())
        }
        actions.downloadPreview()
        assertEquals(PreviewDownload.Downloaded, state.value.previewDownload)
    }

    @Test
    fun cancellationClearsProgressWithoutMarkingDownloaded() = runBlocking {
        val state = MutableStateFlow(ExplorerUiState())
        val downloadJob = Job(coroutineContext[Job])
        val scope = CoroutineScope(Dispatchers.Unconfined + downloadJob)
        val actions = ExplorerPreviewActions(state, scope, target, FilePreviewManager(target), { _, onProgress ->
            onProgress(512, 1_024)
            awaitCancellation()
        }, isRemote = true)

        actions.openDownloadPrompt(apk)
        actions.downloadPreview()
        assertEquals(PreviewDownload.Downloading(50), state.value.previewDownload)

        downloadJob.cancel()
        assertNull(state.value.previewDownload)
        assertNull(state.value.errorMessage)
    }
}
