package com.fileapex.ui.explorer

import com.fileapex.data.settings.ExplorerViewMode
import androidx.compose.runtime.Composable
import com.fileapex.data.settings.ExplorerSort
import com.fileapex.data.settings.ExplorerSortMode
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fileapex.ui.rememberKept
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import com.fileapex.presentation.LocalRecursiveSearch
import com.fileapex.presentation.LocalSearchListing
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.data.identity.LocalDeviceNameStore
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.settings.KineticStyle
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.LocalKineticStyle
import com.fileapex.data.settings.traits
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.storageToolsSupported
import com.fileapex.presentation.BrowseTarget
import com.fileapex.platform.StorageCategory
import com.fileapex.presentation.ExplorerListOrdering
import com.fileapex.presentation.explorer.FolderSide
import com.fileapex.ui.ExplorerPaneFocus
import com.fileapex.ui.ExplorerPaneId
import com.fileapex.ui.LocalExplorerPaneFocus

internal class ExplorerScope(val inputs: ExplorerInputs, val live: ExplorerLive, val frame: ExplorerFrame)

@Composable
internal fun rememberExplorerScope(inputs: ExplorerInputs): ExplorerScope {
    val live = rememberKept("live") { ExplorerLive() }
    with(inputs) {
        val state by viewModel.uiState.collectAsState()
    val toolsAvailable = ExplorerToolsPolicy.isToolsAvailable(
        isLocal = target is BrowseTarget.Local,
        isPicker = onPickFiles != null,
        supported = storageToolsSupported()
    )
    val favoritesAvailable = ExplorerFavoritesPolicy.isAvailable(isLocal = target is BrowseTarget.Local, isPicker = onPickFiles != null)
    val fabMode = ExplorerFabMode.of(onPickFiles != null, state.isSelectionMode, state.selectedFileIds.size, state.isMultiCopying)
    val showCopyFabs = fabMode != ExplorerFabMode.None
    val topBarTitle = titleOverride
        ?: if (target is BrowseTarget.Local) stringRes("local_files") else state.deviceTitle


    val paneFocus = LocalExplorerPaneFocus.current
    val splitOpen = ExplorerSplitPolicy.isSplitOpen(hostSplit, state.viewMode, target)
    val folderPane = ExplorerSplitPolicy.showFolderPane(
        layoutExpanded = layoutExpanded,
        isPrimaryPane = paneId == ExplorerPaneId.Primary,
        isPicker = onPickFiles != null || viewModelKey == "friend-file-pick",
        splitOpen = splitOpen
    )
    val backEnabled = when {
        paneFocus == null -> true
        !splitOpen && paneId == ExplorerPaneId.Primary -> true
        else -> paneFocus.active == paneId
    }
        val savedSort by FileApexServices.settings.explorer.sort.collectAsState()
        val photosRoot = com.fileapex.platform.ExternalFolders.access?.photosRoot
        val inPhotos = target is BrowseTarget.Local && photosRoot != null && com.fileapex.util.PathUtils.isWithinRoot(com.fileapex.util.PathUtils.normalize(state.currentPath), photosRoot)
        // A library reads newest first until the owner picks another order there; the folder sort stays theirs everywhere else.
        var photosSort by rememberKept("photos-sort") { mutableStateOf(ExplorerSort(ExplorerSortMode.Date)) }
        val sort = if (inPhotos) photosSort else savedSort
        val showHiddenSetting by FileApexServices.settings.explorer.showHidden.collectAsState()
        val gridSize by FileApexServices.settings.explorer.gridSize.collectAsState()
        val includeHidden = target is BrowseTarget.Local && showHiddenSetting
        val filterQueryState = rememberKept("filter", state.currentPath) { mutableStateOf("") }
        val filterQuery by filterQueryState
        val canSearchSubfolders = target is BrowseTarget.Local
        val searchSubfoldersState = rememberKept("subfolders", state.currentPath) { mutableStateOf(false) }
        val searchSubfolders by searchSubfoldersState
        val recursiveListing by produceState<LocalSearchListing?>(
            initialValue = null,
            canSearchSubfolders,
            state.currentPath,
            filterQuery,
            searchSubfolders,
            sort,
            includeHidden
        ) {
            value = if (canSearchSubfolders && searchSubfolders && filterQuery.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    LocalRecursiveSearch.search(state.currentPath, filterQuery, sort.mode, sort.reversed, includeHidden)
                }
            } else {
                null
            }
        }
    val typeFilterState = rememberKept("type", state.currentPath) { mutableStateOf<StorageCategory?>(null) }
    val typeFilter by typeFilterState
    val visibleDirectories = remember(state.contentDirectories, filterQuery, sort, recursiveListing, typeFilter) {
        if (typeFilter != null) emptyList()
        else recursiveListing?.directories ?: ExplorerListOrdering.apply(state.contentDirectories, filterQuery, sort.mode, sort.reversed)
    }
    val visibleFiles = remember(state.contentFiles, filterQuery, sort, recursiveListing, typeFilter) {
        recursiveListing?.files?.let { found -> typeFilter?.let { kind -> ExplorerListOrdering.apply(found, "", sort.mode, sort.reversed, kind) } ?: found }
            ?: ExplorerListOrdering.apply(state.contentFiles, filterQuery, sort.mode, sort.reversed, typeFilter)
    }
    val typeChips = remember(state.contentDirectories, state.contentFiles, typeFilter) {
        ExplorerListOrdering.typeChips(state.contentDirectories + state.contentFiles, typeFilter)
    }
    val openActionLabel = stringRes("open")
    val showInFolderLabel = stringRes("show_in_folder")
    val undoLabel = stringRes("undo")
    val ownedFocus = paneFocus ?: remember { ExplorerPaneFocus() }
    val jadedOrbital = LocalAppTheme.current.traits.orbitalHome &&
        LocalKineticStyle.current == KineticStyle.JADED_STEEL
        val frame = ExplorerFrame(
            state, toolsAvailable, favoritesAvailable, showCopyFabs, topBarTitle, paneFocus, splitOpen, folderPane, backEnabled, visibleDirectories, visibleFiles,
            openActionLabel, showInFolderLabel, undoLabel, ownedFocus, jadedOrbital, filterQueryState, searchSubfoldersState, canSearchSubfolders,
            sort = sort,
            onSortSelect = { mode -> if (inPhotos) photosSort = photosSort.select(mode) else FileApexServices.settings.explorer.setSort(sort.select(mode)) },
            showHidden = if (target is BrowseTarget.Local) showHiddenSetting else null,
            onShowHiddenChange = FileApexServices.settings.explorer::setShowHidden,
            onNewFolder = if (target is BrowseTarget.Local || target is BrowseTarget.Remote) viewModel.mutations::createFolder else null,
            typeFilterState = typeFilterState,
            typeChips = typeChips,
            gridSize = gridSize.takeIf { state.viewMode == ExplorerViewMode.Grid },
            onGridSizeChange = FileApexServices.settings.explorer::setGridSize,
            newFolderNameState = rememberKept("new-folder") { mutableStateOf(null) },
            renameRequestState = rememberKept("rename") { mutableStateOf(emptyList()) },
            searchHost = remember { com.fileapex.ui.SearchHost() }
        )
        return ExplorerScope(inputs, live, frame)
    }
}

internal object ExplorerToolsPolicy {
    fun isToolsAvailable(isLocal: Boolean, isPicker: Boolean, supported: Boolean): Boolean =
        isLocal && !isPicker && supported
}

internal object ExplorerFavoritesPolicy {
    fun isAvailable(isLocal: Boolean, isPicker: Boolean): Boolean = isLocal && !isPicker
}

internal object ExplorerSplitPolicy {
    fun isSplitOpen(
        hostSplit: Boolean,
        viewMode: ExplorerViewMode,
        target: BrowseTarget
    ): Boolean = hostSplit &&
        viewMode == ExplorerViewMode.Split &&
        (target is BrowseTarget.Local || target is BrowseTarget.Remote || target is BrowseTarget.Demo)

    fun showFolderPane(
        layoutExpanded: Boolean,
        isPrimaryPane: Boolean,
        isPicker: Boolean,
        splitOpen: Boolean
    ): Boolean = layoutExpanded && isPrimaryPane && !isPicker && !splitOpen

    /** Stacked phone split view gets compact pane chrome across all themes so file rows stay usable. */
    fun isCompactStackedSplit(splitOpen: Boolean, layoutExpanded: Boolean): Boolean =
        splitOpen && !layoutExpanded

    /** This device's files sit on the left and the remote device on the right, whichever pane was opened first. */
    fun primaryPaneFirst(primary: BrowseTarget, secondary: BrowseTarget): Boolean =
        !(primary is BrowseTarget.Remote && secondary is BrowseTarget.Local)

    /** The two folders in the order they are on screen: upper or left first. */
    fun asShown(primary: FolderSide, secondary: FolderSide): Pair<FolderSide, FolderSide> =
        if (primaryPaneFirst(primary.target, secondary.target)) primary to secondary else secondary to primary

    fun defaultSecondaryLocalTarget(): BrowseTarget.Local {
        val identity = FileApexServices.localIdentity
        return BrowseTarget.Local(
            deviceId = LocalIdentity.LOCAL_DEVICE_ID,
            displayName = AppI18n.t("this_device_named", LocalDeviceNameStore.current()),
            rootPath = identity.rootPath
        )
    }
}

internal object ExplorerWindowExpansionPolicy {
    fun shouldExpandDesktopWindow(isPicker: Boolean): Boolean = !isPicker
}
