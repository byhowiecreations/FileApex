package com.fileapex.ui.explorer

import com.fileapex.data.settings.ExplorerViewMode
import com.fileapex.ui.FileExplorerScreen
import com.fileapex.ui.activePaneGlow
import com.fileapex.ui.LOCAL_SECONDARY_VM_KEY
import com.fileapex.ui.ExplorerNavigationAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import com.fileapex.presentation.ExplorerViewModel
import com.fileapex.presentation.explorer.FolderSide
import com.fileapex.domain.demo.DemoModeState
import com.fileapex.i18n.stringRes
import com.fileapex.domain.browse.LocationView
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerActionCopy
import com.fileapex.ui.AdaptiveExplorerView
import com.fileapex.ui.DemoModeBanner
import com.fileapex.ui.ExplorerPaneId
import com.fileapex.ui.LocalExplorerPaneFocus
import com.fileapex.ui.PaneSourceLabel
import com.fileapex.ui.SecondarySourcePicker
import com.fileapex.ui.adaptive.CompactHomeTitleBand
import com.fileapex.ui.adaptive.CompactHomeTitleStyle
import com.fileapex.ui.dnd.ExplorerDropHighlight
import com.fileapex.ui.dnd.LocalExplorerDropHighlight
import com.fileapex.ui.dnd.localFolderDropTarget
import com.fileapex.ui.theme.KineticStyleLook

@Composable
internal fun ExplorerScope.ExplorerBody(dropHighlight: ExplorerDropHighlight, openFolder: String, acceptDrop: (List<String>) -> Unit) {
    with(inputs) { with(frame) { with(live) {
        if (!ExplorerOpenPage()) {
        val thumbnailFetcher = rememberRemoteThumbnailFetcher(target)
        CompositionLocalProvider(
            LocalExplorerDropHighlight provides dropHighlight,
            LocalRemoteThumbnailFetcher provides thumbnailFetcher
        ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .localFolderDropTarget(
                    enabled = !splitOpen,
                    onHoverChanged = { active -> if (!active) dropHighlight.clearHover() },
                    onDragMove = { position -> dropHighlight.hoverAt(position, openFolder) },
                    onDragEnded = { dropHighlight.clear() },
                    onFiles = acceptDrop
                )
                .pointerInput(paneId, ownedFocus, splitOpen) {
                    if (splitOpen && paneId == ExplorerPaneId.Primary) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press) {
                                ownedFocus.active = paneId
                            }
                        }
                    }
                }
        ) {
            when {
                state.isLoading &&
                    state.paneDirectories.isEmpty() &&
                    state.paneFiles.isEmpty() &&
                    state.contentDirectories.isEmpty() &&
                    state.contentFiles.isEmpty() -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        ExplorerHeader()
                        val breadcrumbLabel = when {
                            splitOpen && paneId == ExplorerPaneId.Primary ->
                                if (target is BrowseTarget.Local) stringRes("pane_local") else target.displayName
                            !paneLabel.isNullOrBlank() -> paneLabel
                            else -> null
                        }
                        ExplorerPanes(this@ExplorerBody, breadcrumbLabel, dropHighlight, openFolder, acceptDrop)
                    }
                }
            }
            ExplorerBodyOverlays()
        }
        }
        }
    } } }
}

@Composable
internal fun ExplorerScope.ExplorerHeader() {
    with(inputs) { with(frame) { with(live) {
        if (embeddedInCompactShell) {
            CompactHomeTitleBand(
                primaryLine = "FileApex",
                secondaryLine = null,
                style = CompactHomeTitleStyle.Detail,
                onOpenTransferQueue = onOpenTransferQueue,
                showCloseService = onExitApp != null,
                onCloseService = onExitApp,
                actions = {
                    ExplorerNavigationAction(
                        state = state,
                        embeddedInCompactShell = true,
                        onNavigate = {
                            if (!viewModel.handleBackNavigation()) {
                                onBack()
                            }
                        },
                        onBack = onBack
                    )
                    ExplorerTopBarActions(
                        state = state,
                        embeddedInCompactShell = true,
                        viewModel = viewModel,
                        onOpenTools = if (toolsAvailable) ({ toolsOpen = true }) else null,
                        onOpenFavorites = if (favoritesAvailable) ({ favoritesOpen = true }) else null,
                        onPickFiles = onPickFiles
                    )
                }
            )
        }
        if (target is BrowseTarget.Demo) {
            DemoModeBanner(
                onExitDemo = {
                    DemoModeState.exitDemo()
                    onBack()
                }
            )
        }
        if (state.isRemoteTarget && (state.isLoading || state.isRefreshing)) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = if (jadedOrbital) KineticStyleLook.steel else MaterialTheme.colorScheme.primary,
                trackColor = if (jadedOrbital) KineticStyleLook.steel.copy(alpha = 0.15f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
            )
        } else {
            Spacer(modifier = Modifier.height(3.dp))
        }
        ExplorerSelectionStrip()
        if (state.isSelectionMode && state.selectedFileIds.isNotEmpty()) {
            Text(
                text = ExplorerActionCopy.SELECTION_MODE_HELPER,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (state.canPaste && !state.isSelectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringRes("ready_to_paste", state.clipboardLabel ?: stringRes("file_s")),
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (jadedOrbital) KineticStyleLook.steel else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = viewModel::pasteHere) {
                    Text(
                        text = stringRes("paste_here"),
                        color = if (jadedOrbital) KineticStyleLook.steel else Color.Unspecified
                    )
                }
                IconButton(onClick = viewModel::clearPendingCopy) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringRes("clear_pending_copy"),
                        tint = if (jadedOrbital) KineticStyleLook.steel else MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    } } }
}

@Composable
internal fun ColumnScope.ExplorerPanes(
    notes: ExplorerScope,
    breadcrumbLabel: String?,
    dropHighlight: ExplorerDropHighlight,
    openFolder: String,
    acceptDrop: (List<String>) -> Unit
) {
    with(notes) { with(inputs) { with(frame) { with(live) {
        if (splitOpen) {
            val secondaryLocal = remember(target.deviceId) {
                ExplorerSplitPolicy.defaultSecondaryLocalTarget()
            }
            val rightTarget = secondaryTarget ?: secondaryLocal
            val rightKey = if (rightTarget is BrowseTarget.Remote) {
                rightTarget.deviceId
            } else {
            LOCAL_SECONDARY_VM_KEY
            }
            val focus = LocalExplorerPaneFocus.current
            val glow = if (jadedOrbital) KineticStyleLook.steel else MaterialTheme.colorScheme.primary
            val leftActive = focus == null || focus.active == ExplorerPaneId.Primary
            val rightActive = focus?.active == ExplorerPaneId.Secondary
            @Composable
            fun LeftPane(modifier: Modifier) {
                Column(
                    modifier = modifier
                        .activePaneGlow(leftActive, glow)
                        .localFolderDropTarget(
                            enabled = true,
                            onHoverChanged = { active -> if (!active) dropHighlight.clearHover() },
                            onDragMove = { position -> dropHighlight.hoverAt(position, openFolder) },
                            onDragEnded = { dropHighlight.clear() },
                            onFiles = acceptDrop
                        )
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Press) {
                                        focus?.active = ExplorerPaneId.Primary
                                    }
                                }
                            }
                        }
                ) {
                    val leftLabel = if (target is BrowseTarget.Local) stringRes("pane_local") else target.displayName
                    if (onSwitchPrimaryPeer != null && target !is BrowseTarget.Local) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                PaneSourceLabel(leftLabel)
                            }
                            TextButton(
                                onClick = onSwitchPrimaryPeer,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = stringRes("switch_remote_peer"),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        PaneSourceLabel(leftLabel)
                    }
                    val compactSplit = LocalCompactStackedSplit.current
                    if (!compactSplit) {
                        Spacer(modifier = Modifier.height(3.dp))
                    }
                    CompactLocationRow(
                        target = target,
                        view = LocationView.SplitView,
                        path = state.currentPath,
                        loadPlaces = viewModel.browser::places,
                        browseRoot = viewModel.browseRootPath(),
                        onJump = viewModel::openPath,
                        frame = notes.frame,
                        compactSplit = compactSplit
                    )
                    ExplorerFilterBarWithSubfolders(frame = notes.frame)
                    AdaptiveExplorerView(
                        isWideDisplay = false,
                        viewMode = ExplorerViewMode.List,
                        panePath = state.panePath,
                        paneDirectories = state.paneDirectories,
                        contentDirectories = visibleDirectories,
                        contentFiles = visibleFiles,
                        selectedFolderPath = state.selectedFolderPath,
                        canNavigateUp = state.canNavigateUp,
                        isSelectionMode = state.isSelectionMode,
                        selectedFileIds = state.selectedFileIds,
                        isRemoteTarget = target is BrowseTarget.Remote,
                        sourceDeviceId = (target as? BrowseTarget.Remote)?.deviceId,
                        loadingFolderPath = null,
                        isLoading = false,
                        onNavigateUp = viewModel::navigateUp,
                        onPaneFolderClick = viewModel::onPaneFolderClick,
                        onContentDirectoryClick = viewModel::onContentDirectoryClick,
                        onFileOpen = fileTap(onPickFiles != null, viewModel::onFileClick, if (state.isSelectionMode) viewModel::onFileClick else viewModel::onFileLongClick),
                        onFileLongPress = viewModel::onFileLongClick,
                        onPreviewFirstSplitPaneFolder = viewModel::previewFirstSplitPaneFolder,
                        onFileSelectExclusive = viewModel::selectFileExclusive,
                        onFileToggleSelect = viewModel::toggleFileSelectionDesktop,
                        onFileExtendSelect = viewModel::extendFileSelection,
                        onFileActivate = fileTap(onPickFiles != null, viewModel::activateFile, if (state.isSelectionMode) viewModel::onFileClick else viewModel::onFileLongClick),
                        onCopyItem = viewModel::copyItem,
                        onSendItemToDevice = viewModel::sendItemToDevices,
                        onDownloadItem = viewModel::downloadItem,
                        contentBottomPadding = if (showCopyFabs) ExplorerFabMode.ColumnClearance else 24.dp,
                        contentDropPath = state.currentPath,
                        scrollMemory = scrollMemory,
                        listingError = state.listingError,
                        modifier = Modifier.weight(1f).fillMaxWidth().then(notes.explorerKeys())
                    )
                }
            }
            @Composable
            fun RightPane(modifier: Modifier) {
                Column(
                    modifier = modifier
                        .activePaneGlow(rightActive, glow)
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Press) {
                                        focus?.active = ExplorerPaneId.Secondary
                                    }
                                }
                            }
                        }
                ) {
                    val rightViewModel: ExplorerViewModel = viewModel(key = rightKey) { ExplorerViewModel(rightTarget) }
                    val rightState by rightViewModel.uiState.collectAsState()
                    SecondarySourcePicker(
                        secondaryTarget = secondaryTarget,
                        readyDevices = readyDevices,
                        onSelectLocal = onSelectSecondaryLocal,
                        onSelectDevice = onSelectSecondaryDevice,
                        trailing = {
                            CompareFoldersButton(
                                folders = ExplorerSplitPolicy.asShown(
                                    FolderSide(target, state.currentPath),
                                    FolderSide(rightTarget, rightState.currentPath)
                                ),
                                copyScope = viewModel.viewModelScope
                            )
                        }
                    )
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        FileExplorerScreen(
                            target = rightTarget,
                            onBack = {},
                            embeddedInCompactShell = false,
                            paneId = ExplorerPaneId.Secondary,
                            hostSplit = false,
                            layoutExpanded = false,
                            showTopBar = false,
                            paneLabel = null,
                            viewModelKey = rightKey,
                            viewModel = rightViewModel
                        )
                    }
                }
            }
            val primaryFirst = ExplorerSplitPolicy.primaryPaneFirst(target, rightTarget)
            if (layoutExpanded) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (primaryFirst) LeftPane(Modifier.weight(1f).fillMaxHeight()) else RightPane(Modifier.weight(1f).fillMaxHeight())
                    VerticalDivider()
                    if (primaryFirst) RightPane(Modifier.weight(1f).fillMaxHeight()) else LeftPane(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                CompositionLocalProvider(LocalCompactStackedSplit provides ExplorerSplitPolicy.isCompactStackedSplit(splitOpen, layoutExpanded)) {
                    Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (primaryFirst) LeftPane(Modifier.weight(1f).fillMaxWidth()) else RightPane(Modifier.weight(1f).fillMaxWidth())
                        HorizontalDivider()
                        if (primaryFirst) RightPane(Modifier.weight(1f).fillMaxWidth()) else LeftPane(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        } else {
            ExplorerSingleFolderView(notes, breadcrumbLabel)
        }
    } } } }
}

@Composable
internal fun ColumnScope.ExplorerSingleFolderView(notes: ExplorerScope, breadcrumbLabel: String?) {
    with(notes) { with(inputs) { with(frame) { with(live) {
        CompactLocationRow(
            target = target,
            view = when {
                splitOpen || paneId == ExplorerPaneId.Secondary -> LocationView.SplitView
                target is BrowseTarget.Local -> LocationView.LocalFiles
                else -> LocationView.Remote
            },
            path = state.currentPath,
            loadPlaces = viewModel.browser::places,
            browseRoot = viewModel.browseRootPath(),
            onJump = viewModel::openPath,
            frame = frame,
            compactSplit = LocalCompactStackedSplit.current
        )
        ExplorerFilterBarWithSubfolders(frame = frame, leading = filterBarLeading)
        AdaptiveExplorerView(
            isWideDisplay = folderPane,
            sortMode = sort.mode,
            sortReversed = sort.reversed,
            onSortModeChange = onSortSelect,
            viewMode = if (state.viewMode == ExplorerViewMode.Split) ExplorerViewMode.List else state.viewMode,
            panePath = state.panePath,
            paneDirectories = state.paneDirectories,
            contentDirectories = visibleDirectories,
            contentFiles = visibleFiles,
            selectedFolderPath = state.selectedFolderPath,
            canNavigateUp = state.canNavigateUp,
            isSelectionMode = state.isSelectionMode,
            selectedFileIds = state.selectedFileIds,
            isRemoteTarget = state.isRemoteTarget,
            sourceDeviceId = state.sourceDeviceId,
            loadingFolderPath = state.loadingFolderPath,
            isLoading = state.isLoading,
            onNavigateUp = viewModel::navigateUp,
            onPaneFolderClick = viewModel::onPaneFolderClick,
            onContentDirectoryClick = viewModel::onContentDirectoryClick,
            onFileOpen = fileTap(onPickFiles != null, viewModel::onFileClick, if (state.isSelectionMode) viewModel::onFileClick else viewModel::onFileLongClick),
            onFileLongPress = viewModel::onFileLongClick,
            onPreviewFirstSplitPaneFolder = viewModel::previewFirstSplitPaneFolder,
            onFileSelectExclusive = viewModel::selectFileExclusive,
            onFileToggleSelect = viewModel::toggleFileSelectionDesktop,
            onFileExtendSelect = viewModel::extendFileSelection,
            onFileActivate = fileTap(onPickFiles != null, viewModel::activateFile, if (state.isSelectionMode) viewModel::onFileClick else viewModel::onFileLongClick),
            onCopyItem = viewModel::copyItem,
            onSendItemToDevice = viewModel::sendItemToDevices,
            onDownloadItem = viewModel::downloadItem,
            contentBottomPadding = if (showCopyFabs) ExplorerFabMode.ColumnClearance else 24.dp,
            contentDropPath = state.currentPath,
            scrollMemory = scrollMemory,
            listingError = state.listingError,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(notes.explorerKeys())
        )
    } } } }
}

private fun fileTap(
    picking: Boolean,
    open: (com.fileapex.domain.model.RemoteFileItem) -> Unit,
    pick: (com.fileapex.domain.model.RemoteFileItem) -> Unit
): (com.fileapex.domain.model.RemoteFileItem) -> Unit = { item ->
    if (picking) pick(item) else open(item)
}
