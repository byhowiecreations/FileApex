package com.fileapex.ui.explorer

import com.fileapex.data.settings.ExplorerGridSize
import com.fileapex.data.settings.ExplorerSort
import com.fileapex.data.settings.ExplorerSortMode
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.platform.StorageCategory
import com.fileapex.presentation.ExplorerUiState
import com.fileapex.ui.ExplorerPaneFocus

internal class ExplorerFrame(
    val state: ExplorerUiState,
    val toolsAvailable: Boolean,
    val favoritesAvailable: Boolean,
    val showCopyFabs: Boolean,
    val topBarTitle: String,
    val paneFocus: ExplorerPaneFocus?,
    val splitOpen: Boolean,
    val folderPane: Boolean,
    val backEnabled: Boolean,
    val visibleDirectories: List<RemoteFileItem>,
    val visibleFiles: List<RemoteFileItem>,
    val openActionLabel: String,
    val showInFolderLabel: String,
    val undoLabel: String,
    val ownedFocus: ExplorerPaneFocus,
    val jadedOrbital: Boolean,
    val filterQueryState: MutableState<String>,
    val searchSubfoldersState: MutableState<Boolean>,
    val canSearchSubfolders: Boolean,
    val sort: ExplorerSort,
    val onSortSelect: (ExplorerSortMode) -> Unit,
    /** Null where the choice does not apply (another device's files, the demo). */
    val showHidden: Boolean?,
    val onShowHiddenChange: (Boolean) -> Unit,
    /** Null where folders cannot be made here (another device's files, the demo). */
    val onNewFolder: ((String) -> Unit)?,
    val typeFilterState: MutableState<StorageCategory?>,
    /** Empty when no type chip would narrow this folder ([ExplorerListOrdering.typeChips]). */
    val typeChips: List<StorageCategory>,
    /** Null outside grid view. */
    val gridSize: ExplorerGridSize?,
    val onGridSizeChange: (ExplorerGridSize) -> Unit,
    /** The New folder dialog's text while it is open, null when closed; the menu and the keyboard both open it. */
    val newFolderNameState: MutableState<TextFieldValue?>,
    /** The item F2 asked to rename, null when no rename dialog is open. */
    /** The items a rename dialog is open for; empty when none is. */
    val renameRequestState: MutableState<List<RemoteFileItem>>,
    /** The open search pill, so a press outside it can close it. */
    val searchHost: com.fileapex.ui.SearchHost
) {
    var filterQuery by filterQueryState
    var searchSubfolders by searchSubfoldersState
    var typeFilter by typeFilterState
    var newFolderName by newFolderNameState
    var renameRequest by renameRequestState
}
