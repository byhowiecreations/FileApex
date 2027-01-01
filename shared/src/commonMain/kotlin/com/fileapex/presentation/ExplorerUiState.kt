package com.fileapex.presentation

import com.fileapex.data.files.BulkRename
import com.fileapex.data.files.RenameStep
import com.fileapex.data.settings.ExplorerViewMode
import androidx.compose.ui.graphics.ImageBitmap
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.platform.TrashUndo

/** What the snackbar Undo takes back. */
sealed interface ExplorerUndo {
    /** Each moved entry's new path and the one it had before. */
    data class Move(val moved: List<Pair<String, String>>) : ExplorerUndo

    /** The items are in the trash of this device. */
    data class Trash(val undo: TrashUndo) : ExplorerUndo

    /** The items are in the trash of the other device, which gave these tokens. */
    data class RemoteTrash(val tokens: List<String>) : ExplorerUndo

    /** What [BulkRename.run] returned. */
    data class Rename(val back: List<RenameStep>) : ExplorerUndo
}

/** Items the trash could not take; the user decides whether to delete them for good. [reason] says why the trash failed. */
data class PermanentDeleteOffer(val paths: List<String>, val names: List<String>, val reason: String)

data class ExplorerUiState(
    val deviceTitle: String = "",
    /** Navigated folder for list, paste, and transfers. Split-pane preview must not change this. */
    val currentPath: String = "",
    /** Folders shown in the wide left pane. */
    val panePath: String = "",
    /** Parent within the browse root only; null means back should leave the explorer. */
    val parentPath: String? = null,
    val canNavigateUp: Boolean = false,
    val paneDirectories: List<RemoteFileItem> = emptyList(),
    val paneFiles: List<RemoteFileItem> = emptyList(),
    val contentDirectories: List<RemoteFileItem> = emptyList(),
    val contentFiles: List<RemoteFileItem> = emptyList(),
    val selectedFolderPath: String? = null,
    val loadingFolderPath: String? = null,
    val isLoading: Boolean = false,
    /** True once the first listing has arrived, failed, or stopped for a PIN; until then a remote device is still being accessed. */
    val firstListingSettled: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    /** Why this page has never shown a folder; null once one was listed. Shown in place of the empty folder text. */
    val listingError: String? = null,
    val permanentDeleteOffer: PermanentDeleteOffer? = null,
    val statusMessage: String? = null,
    /** "Sending to" for a send that just started; not shown where the transfer banner already shows it. */
    val sendingMessage: String? = null,
    /** Local paths from the last completed download, for the snackbar Open / Show-in-folder action. */
    val lastDownloadedPaths: List<String> = emptyList(),
    /** The last move or rename, for the snackbar Undo action. */
    val undo: ExplorerUndo? = null,
    val clipboardLabel: String? = null,
    val canPaste: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedFileIds: Set<String> = emptySet(),
    val canDownloadSelection: Boolean = false,
    val isRemoteTarget: Boolean = false,
    val previewItem: RemoteFileItem? = null,
    val previewText: String? = null,
    val previewImage: ImageBitmap? = null,
    val previewPages: List<ImageBitmap> = emptyList(),
    val isPreviewLoading: Boolean = false,
    val canDownloadPreview: Boolean = false,
    val previewDownloads: Map<RemoteFileItem, PreviewDownload> = emptyMap(),
    val isDownloading: Boolean = false,
    val showMultiCopyIntro: Boolean = false,
    val showMultiCopyPicker: Boolean = false,
    val multiCopyOptions: List<MultiCopyDeviceOption> = emptyList(),
    val selectedMultiCopyDeviceIds: Set<String> = emptySet(),
    val isMultiCopying: Boolean = false,
    /** When set, explorer must collect PIN before continuing navigation (idle expiry). */
    val pendingPinUnlock: Boolean = false,
    val pinUnlockError: String? = null,
    val viewMode: ExplorerViewMode = ExplorerViewMode.List,
    val sourceDeviceId: String? = null,
) {
    val previewDownload: PreviewDownload? get() = previewItem?.let(previewDownloads::get)
    val isPreviewDownloading: Boolean get() = previewDownloads.values.any { it is PreviewDownload.Downloading }

    /** The listing did not arrive. A folder already on screen stays there, so only a page without one names [message] as its content. */
    fun withListingFailure(message: String): ExplorerUiState = copy(
        isLoading = false,
        firstListingSettled = true,
        loadingFolderPath = null,
        isRefreshing = false,
        errorMessage = message,
        listingError = if (currentPath.isBlank()) message else null
    )

    /** The PIN question was closed without an answer. Like a failure, except that nothing has to be announced. */
    fun withPinCancelled(reason: String): ExplorerUiState =
        withListingFailure(reason).copy(errorMessage = errorMessage, pendingPinUnlock = false, pinUnlockError = null)
}

sealed interface PreviewDownload {
    data class Downloading(val percent: Int? = null) : PreviewDownload
    data object Downloaded : PreviewDownload
    data class Failed(val message: String) : PreviewDownload
}
