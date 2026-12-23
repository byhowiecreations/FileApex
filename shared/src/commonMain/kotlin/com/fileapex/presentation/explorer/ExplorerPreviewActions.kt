package com.fileapex.presentation.explorer

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.preview.FilePreviewManager
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.platform.decodeImageBytes
import com.fileapex.platform.decodeLocalImageFile
import com.fileapex.platform.PDF_PREVIEW_MAX_PAGES
import com.fileapex.platform.PDF_PREVIEW_WIDTH_PX
import com.fileapex.platform.canRenderPdf
import com.fileapex.platform.renderPdfPages
import com.fileapex.platform.previewMaxEdgePx
import com.fileapex.platform.DownloadsPaths
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import com.fileapex.presentation.PreviewDownload
import com.fileapex.util.LatestJob
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ExplorerPreviewActions(
    private val _uiState: MutableStateFlow<ExplorerUiState>,
    private val viewModelScope: CoroutineScope,
    private val target: BrowseTarget,
    private val preview: FilePreviewManager,
    private val downloadRemote: (suspend (RemoteFileItem, (Long, Long) -> Unit) -> List<String>)?,
    private val isRemote: Boolean
) {
    /** Only the newest preview load may write its result, and closing the preview stops the load. */
    private val latestPreview = LatestJob(viewModelScope)

    fun openImagePreview(item: RemoteFileItem) {
        if (target is BrowseTarget.Local) {
            latestPreview.launch {
                _uiState.update {
                    it.copy(
                        previewItem = item,
                        previewText = null,
                        previewImage = null,
                        isPreviewLoading = true,
                        canDownloadPreview = false,
                        statusMessage = null,
                        errorMessage = null
                    )
                }
                val bitmap = withContext(Dispatchers.IO) {
                    decodeLocalImageFile(item.absolutePath, previewMaxEdgePx().coerceAtMost(1600))
                }
                if (bitmap == null) {
                    _uiState.update {
                        it.copy(
                            previewItem = null,
                            previewImage = null,
                            isPreviewLoading = false,
                            errorMessage = AppI18n.t("preview_failed")
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(previewImage = bitmap, isPreviewLoading = false)
                    }
                }
            }
            return
        }
        if (!preview.previewFits(item, FilePreviewManager.MAX_PREVIEW_BYTES)) {
            openDownloadPrompt(item)
            return
        }
        latestPreview.launch {
            _uiState.update {
                it.copy(
                    previewItem = item,
                    previewText = null,
                    previewImage = null,
                    isPreviewLoading = true,
                    canDownloadPreview = isRemote,
                    statusMessage = null,
                    errorMessage = null
                )
            }
            cancellableCatching("ExplorerPreviewActions openImagePreview 2") {
                val bytes = withContext(Dispatchers.IO) {
                    preview.loadPreviewBytes(item, FilePreviewManager.MAX_PREVIEW_BYTES)
                }
                withContext(Dispatchers.Default) { decodeImageBytes(bytes, maxEdge = previewMaxEdgePx().coerceAtMost(1600)) }
                    ?: error("Unable to decode image")
            }.fold(
                onSuccess = { bitmap ->
                    _uiState.update {
                        it.copy(
                            previewImage = bitmap,
                            isPreviewLoading = false
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            previewImage = null,
                            isPreviewLoading = false,
                            errorMessage = UserFacingErrors.message(error, "preview_failed")
                        )
                    }
                }
            )
        }
    }

    fun openTextPreview(item: RemoteFileItem) {
        if (!preview.previewFits(item, FilePreviewManager.MAX_TEXT_PREVIEW_BYTES)) {
            openDownloadPrompt(item)
            return
        }
        latestPreview.launch {
            _uiState.update {
                it.copy(
                    previewItem = item,
                    previewImage = null,
                    previewText = null,
                    isPreviewLoading = true,
                    canDownloadPreview = isRemote,
                    statusMessage = null,
                    errorMessage = null
                )
            }
            cancellableCatching("ExplorerPreviewActions openTextPreview 2") {
                withContext(Dispatchers.IO) {
                    preview.loadPreviewBytes(item, FilePreviewManager.MAX_TEXT_PREVIEW_BYTES)
                        .decodeToString()
                        .take(12_000)
                }
            }.fold(
                onSuccess = { text ->
                    _uiState.update {
                        it.copy(
                            previewText = text,
                            isPreviewLoading = false
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isPreviewLoading = false,
                            errorMessage = UserFacingErrors.message(error, "preview_failed")
                        )
                    }
                }
            )
        }
    }

    fun openDownloadPrompt(item: RemoteFileItem) {
        latestPreview.cancel()
        _uiState.update {
            it.copy(
                previewItem = item,
                previewText = null,
                previewImage = null,
                previewPages = emptyList(),
                isPreviewLoading = false,
                canDownloadPreview = isRemote,
                statusMessage = null,
                errorMessage = null
            )
        }
    }

    fun openPdfPreview(item: RemoteFileItem) {
        if (!canRenderPdf() || !preview.previewFits(item, FilePreviewManager.MAX_PREVIEW_BYTES)) {
            openDownloadPrompt(item)
            return
        }
        latestPreview.launch {
            _uiState.update {
                it.copy(
                    previewItem = item,
                    previewText = null,
                    previewImage = null,
                    previewPages = emptyList(),
                    isPreviewLoading = true,
                    canDownloadPreview = isRemote,
                    statusMessage = null,
                    errorMessage = null
                )
            }
            val pages = cancellableCatching("ExplorerPreviewActions openPdfPreview") {
                val bytes = withContext(Dispatchers.IO) {
                    preview.loadPreviewBytes(item, FilePreviewManager.MAX_PREVIEW_BYTES)
                }
                withContext(Dispatchers.Default) {
                    renderPdfPages(bytes, PDF_PREVIEW_WIDTH_PX, PDF_PREVIEW_MAX_PAGES)
                }
            }.getOrDefault(emptyList())
            _uiState.update { it.copy(previewPages = pages, isPreviewLoading = false) }
        }
    }

    fun downloadPreview() {
        val current = _uiState.value
        val item = current.previewItem ?: return
        if (!current.canDownloadPreview) return
        val download = downloadRemote ?: return
        viewModelScope.launch {
            val state = _uiState.value
            if (state.isDownloading || state.isPreviewDownloading ||
                state.previewDownloads[item] == PreviewDownload.Downloaded
            ) return@launch
            _uiState.update {
                it.copy(
                    previewDownloads = it.previewDownloads + (item to PreviewDownload.Downloading()),
                    errorMessage = null,
                    statusMessage = null
                )
            }
            try {
                val result = cancellableCatching("ExplorerPreviewActions downloadPreview") {
                    download(item) { received, total ->
                        if (total > 0) updateDownloadProgress(item, received, total)
                    }.also { check(it.isNotEmpty()) { AppI18n.t("download_failed") } }
                }
                result.fold(
                    onSuccess = { paths ->
                        _uiState.update {
                            it.copy(
                                previewDownloads = it.previewDownloads + (item to PreviewDownload.Downloaded),
                                statusMessage = AppI18n.t("downloaded_to", DownloadsPaths.displayPath(paths.first())),
                                lastDownloadedPaths = paths
                            )
                        }
                    },
                    onFailure = { error ->
                        val message = UserFacingErrors.message(error, "download_failed")
                        _uiState.update {
                            it.copy(
                                previewDownloads = it.previewDownloads + (item to PreviewDownload.Failed(message)),
                                errorMessage = message
                            )
                        }
                    }
                )
            } finally {
                _uiState.update {
                    if (it.previewDownloads[item] is PreviewDownload.Downloading) {
                        it.copy(previewDownloads = it.previewDownloads - item)
                    } else it
                }
            }
        }
    }

    private fun updateDownloadProgress(item: RemoteFileItem, received: Long, total: Long) {
        val percent = (received.coerceIn(0L, total).toDouble() / total * 100).toInt()
        _uiState.update {
            val active = it.previewDownloads[item] as? PreviewDownload.Downloading
            if (active != null && percent > (active.percent ?: -1)) {
                it.copy(previewDownloads = it.previewDownloads + (item to PreviewDownload.Downloading(percent)))
            } else it
        }
    }

    fun dismissPreview() {
        latestPreview.cancel()
        _uiState.update {
            it.copy(
                previewItem = null,
                previewText = null,
                previewImage = null,
                previewPages = emptyList(),
                isPreviewLoading = false,
                canDownloadPreview = false
            )
        }
    }
}
