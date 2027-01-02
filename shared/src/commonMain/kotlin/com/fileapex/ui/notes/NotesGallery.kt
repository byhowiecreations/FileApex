package com.fileapex.ui.notes

import com.fileapex.data.bulletin.notesAttachmentIsImage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fileapex.data.bulletin.BulletinFileSets
import com.fileapex.data.note.NoteRecord
import com.fileapex.data.note.files
import com.fileapex.di.FileApexServices
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.preview.ExplorerFileOpenPolicy
import com.fileapex.domain.preview.ExplorerOpenKind
import com.fileapex.domain.preview.FilePreviewManager
import com.fileapex.i18n.stringRes
import com.fileapex.platform.PDF_PREVIEW_MAX_PAGES
import com.fileapex.platform.PDF_PREVIEW_WIDTH_PX
import com.fileapex.platform.canRenderPdf
import com.fileapex.platform.decodeLocalImageFile
import com.fileapex.platform.formatHostFileSize
import com.fileapex.platform.openLocalFile
import com.fileapex.platform.previewMaxEdgePx
import com.fileapex.platform.renderPdfPages
import com.fileapex.platform.shareLocalFiles
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.PreviewDownload
import com.fileapex.ui.KeptWhile
import com.fileapex.ui.explorer.FileViewer
import com.fileapex.ui.explorer.LocalFileActions
import com.fileapex.ui.explorer.ViewerBody
import com.fileapex.ui.loadNotesInlinePreviewBitmap
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The files of one set, one at a time. Only the file on screen is fetched; leaving it stops the download. */
@Composable
internal fun NotesScope.NotesGallery() {
    val openId = live.openFileId ?: return
    val files = BulletinFileSets.rows(frame.displayNotes).firstOrNull { row -> row.files.any { it.noteId == openId } }?.files.orEmpty()
    val index = files.indexOfFirst { it.noteId == openId }
    if (index < 0) {
        // Deleted here or on another device while it was open.
        LaunchedEffect(openId, frame.displayNotes) { if (frame.displayNotes.isNotEmpty()) live.openFileId = null }
        return
    }
    KeptWhile("bulletin-gallery", files.first().noteId) {
        GalleryFile(
            file = files[index],
            position = (index + 1) to files.size,
            onClose = { live.openFileId = null },
            onPrevious = files.getOrNull(index - 1)?.let { { live.openFileId = it.noteId } },
            onNext = files.getOrNull(index + 1)?.let { { live.openFileId = it.noteId } }
        )
    }
}

@Composable
private fun GalleryFile(file: NoteRecord, position: Pair<Int, Int>, onClose: () -> Unit, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?) {
    val name = file.attachmentFileName.orEmpty()
    var body by remember(file.noteId) { mutableStateOf<ViewerBody>(ViewerBody.Loading) }
    var path by remember(file.noteId) { mutableStateOf<String?>(null) }
    var download by remember(file.noteId) { mutableStateOf<PreviewDownload?>(null) }
    val failed = stringRes("could_not_download_attachment")
    LaunchedEffect(file.noteId) {
        loadNotesInlinePreviewBitmap(file.attachmentPreviewBase64)?.let { body = ViewerBody.Image(it) }
        val repository = FileApexServices.noteRepository
        if (repository.attachmentNeedsDownload(file)) download = PreviewDownload.Downloading()
        // Swiping back to a file whose download was just stopped waits for that stop instead of giving up.
        repository.downloadingAttachmentIds.first { file.noteId !in it }
        val fetched = repository.fetchAttachmentIfNeeded(file.noteId, announce = false)
        path = fetched
        download = if (fetched == null) PreviewDownload.Failed(failed) else null
        val full = fetched?.let { loadGalleryBody(name, it, file.attachmentSizeBytes) } ?: ViewerBody.Unsupported
        if (full != ViewerBody.Unsupported || body == ViewerBody.Loading) body = full
    }
    val local = path
    FileViewer(
        name = name,
        sizeText = formatHostFileSize(file.attachmentSizeBytes),
        position = position,
        body = body,
        canDownload = false,
        download = download,
        canStartDownload = false,
        onDownload = {},
        onClose = onClose,
        onPrevious = onPrevious,
        onNext = onNext,
        onShare = local?.takeIf { LocalFileActions.viewerCanShare(usesDesktopFileSelection(), isLocal = true) }?.let { { shareLocalFiles(listOf(it)) } },
        onOpen = local?.let { { openLocalFile(it, name) } }
    )
}

/** What the viewer can show of a file on this device. */
internal suspend fun loadGalleryBody(name: String, path: String, sizeBytes: Long): ViewerBody {
    val preview = FilePreviewManager(BrowseTarget.Local(deviceId = "", displayName = "", rootPath = ""))
    val item = RemoteFileItem(name, path, sizeBytes, lastModified = 0L, isDirectory = false, mimeType = "")
    val kind = if (notesAttachmentIsImage(name)) ExplorerOpenKind.Image else ExplorerFileOpenPolicy.classify(preview, item)
    return cancellableCatching("NotesGallery loadGalleryBody") {
        when {
            kind == ExplorerOpenKind.Image ->
                withContext(Dispatchers.IO) { decodeLocalImageFile(path, previewMaxEdgePx().coerceAtMost(MAX_EDGE_PX)) }?.let { ViewerBody.Image(it) }
            kind == ExplorerOpenKind.Text && preview.previewFits(item, FilePreviewManager.MAX_TEXT_PREVIEW_BYTES) ->
                ViewerBody.Text(withContext(Dispatchers.IO) { preview.loadPreviewBytes(item, FilePreviewManager.MAX_TEXT_PREVIEW_BYTES).decodeToString().take(MAX_TEXT_CHARS) })
            preview.isPdfFile(item) && canRenderPdf() && preview.previewFits(item, FilePreviewManager.MAX_PREVIEW_BYTES) -> {
                val bytes = withContext(Dispatchers.IO) { preview.loadPreviewBytes(item, FilePreviewManager.MAX_PREVIEW_BYTES) }
                withContext(Dispatchers.Default) { renderPdfPages(bytes, PDF_PREVIEW_WIDTH_PX, PDF_PREVIEW_MAX_PAGES) }.takeIf { it.isNotEmpty() }?.let { ViewerBody.Pages(it) }
            }
            else -> null
        }
    }.getOrNull() ?: ViewerBody.Unsupported
}

private const val MAX_EDGE_PX = 1600
private const val MAX_TEXT_CHARS = 12_000
