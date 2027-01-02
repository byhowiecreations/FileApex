package com.fileapex.ui.explorer

import com.fileapex.data.settings.ExplorerViewMode
import com.fileapex.presentation.explorer.ExplorerScrollMemory
import com.fileapex.di.FileApexServices
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.stringRes
import com.fileapex.ui.JadedFolderGlyph
import com.fileapex.ui.dnd.LocalDropParentPath
import com.fileapex.ui.dnd.dropParentOf
import com.fileapex.ui.dnd.reportDropSpot
import com.fileapex.ui.dropDestinationFrame
import com.fileapex.ui.dropTargetHot
import com.fileapex.ui.dropTargetTint
import com.fileapex.ui.EmptyState
import com.fileapex.ui.explorerInk
import com.fileapex.ui.formatBytes
import com.fileapex.ui.listingDropChrome
import com.fileapex.ui.dnd.draggedItems
import com.fileapex.ui.pathsEqual

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExplorerContentPane(
    viewMode: ExplorerViewMode,
    canNavigateUp: Boolean,
    directories: List<RemoteFileItem>,
    files: List<RemoteFileItem>,
    isEmpty: Boolean,
    emptyHint: String,
    isSelectionMode: Boolean,
    selectedFileIds: Set<String>,
    desktopSelection: Boolean,
    isRemoteTarget: Boolean,
    sourceDeviceId: String? = null,
    isLoading: Boolean = false,
    loadingFolderPath: String? = null,
    listPadding: PaddingValues,
    scrollMemory: ExplorerScrollMemory,
    modifier: Modifier,
    onNavigateUp: () -> Unit,
    onDirectoryClick: (RemoteFileItem) -> Unit,
    onFileOpen: (RemoteFileItem) -> Unit,
    onFileLongPress: (RemoteFileItem) -> Unit,
    onFileSelectExclusive: (RemoteFileItem) -> Unit,
    onFileToggleSelect: (RemoteFileItem) -> Unit,
    onFileExtendSelect: (RemoteFileItem) -> Unit,
    onFileActivate: (RemoteFileItem) -> Unit,
    onCopyItem: (RemoteFileItem) -> Unit,
    onSendItemToDevice: (RemoteFileItem) -> Unit,
    onDownloadItem: (RemoteFileItem) -> Unit,
    details: ExplorerDetails? = null
) {
    when (viewMode) {
        ExplorerViewMode.List, ExplorerViewMode.Split -> ExplorerListContent(
            canNavigateUp = canNavigateUp,
            directories = directories,
            files = files,
            isEmpty = isEmpty,
            emptyHint = emptyHint,
            isSelectionMode = isSelectionMode,
            selectedFileIds = selectedFileIds,
            desktopSelection = desktopSelection,
            isRemoteTarget = isRemoteTarget,
            sourceDeviceId = sourceDeviceId,
            isLoading = isLoading,
            loadingFolderPath = loadingFolderPath,
            listPadding = listPadding,
            scrollMemory = scrollMemory,
            modifier = modifier,
            onNavigateUp = onNavigateUp,
            onDirectoryClick = onDirectoryClick,
            onFileOpen = onFileOpen,
            onFileLongPress = onFileLongPress,
            onFileSelectExclusive = onFileSelectExclusive,
            onFileToggleSelect = onFileToggleSelect,
            onFileExtendSelect = onFileExtendSelect,
            onFileActivate = onFileActivate,
            onCopyItem = onCopyItem,
            onSendItemToDevice = onSendItemToDevice,
            onDownloadItem = onDownloadItem,
            details = details
        )
        ExplorerViewMode.Grid -> ExplorerGridContent(
            canNavigateUp = canNavigateUp,
            directories = directories,
            files = files,
            isEmpty = isEmpty,
            emptyHint = emptyHint,
            isSelectionMode = isSelectionMode,
            selectedFileIds = selectedFileIds,
            desktopSelection = desktopSelection,
            isRemoteTarget = isRemoteTarget,
            sourceDeviceId = sourceDeviceId,
            isLoading = isLoading,
            loadingFolderPath = loadingFolderPath,
            listPadding = listPadding,
            scrollMemory = scrollMemory,
            modifier = modifier,
            onNavigateUp = onNavigateUp,
            onDirectoryClick = onDirectoryClick,
            onFileOpen = onFileOpen,
            onFileLongPress = onFileLongPress,
            onFileSelectExclusive = onFileSelectExclusive,
            onFileToggleSelect = onFileToggleSelect,
            onFileExtendSelect = onFileExtendSelect,
            onFileActivate = onFileActivate,
            onCopyItem = onCopyItem,
            onSendItemToDevice = onSendItemToDevice,
            onDownloadItem = onDownloadItem
        )
    }
}

@Composable
private fun ExplorerListContent(
    canNavigateUp: Boolean,
    directories: List<RemoteFileItem>,
    files: List<RemoteFileItem>,
    isEmpty: Boolean,
    emptyHint: String,
    isSelectionMode: Boolean,
    selectedFileIds: Set<String>,
    desktopSelection: Boolean,
    isRemoteTarget: Boolean,
    sourceDeviceId: String? = null,
    isLoading: Boolean = false,
    loadingFolderPath: String? = null,
    scrollMemory: ExplorerScrollMemory,
    listPadding: PaddingValues,
    modifier: Modifier,
    onNavigateUp: () -> Unit,
    onDirectoryClick: (RemoteFileItem) -> Unit,
    onFileOpen: (RemoteFileItem) -> Unit,
    onFileLongPress: (RemoteFileItem) -> Unit,
    onFileSelectExclusive: (RemoteFileItem) -> Unit,
    onFileToggleSelect: (RemoteFileItem) -> Unit,
    onFileExtendSelect: (RemoteFileItem) -> Unit,
    onFileActivate: (RemoteFileItem) -> Unit,
    onCopyItem: (RemoteFileItem) -> Unit,
    onSendItemToDevice: (RemoteFileItem) -> Unit,
    onDownloadItem: (RemoteFileItem) -> Unit,
    details: ExplorerDetails? = null
) {
    Column(modifier.listingDropChrome()) {
        // Above the list, not sticky in it: panes are see-through, so rows would show behind the labels.
        if (details != null) ExplorerDetailsHeader(details, leadingInset = if (isSelectionMode) 108.dp else 68.dp)
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            state = rememberFolderListState(scrollMemory, if (canNavigateUp) 1 else 0),
            contentPadding = listPadding
        ) {
            if (canNavigateUp) {
                item(key = "parent") {
                    ParentRow(
                        onClick = onNavigateUp,
                        isLoading = isLoading && loadingFolderPath != null && !directories.any { pathsEqual(it.absolutePath, loadingFolderPath) }
                    )
                }
            }
            if (isEmpty) {
                item(key = "content-empty") {
                    EmptyHint(emptyHint)
                }
            }
            items(directories, key = { "dir-${it.id}" }) { dir ->
                DirectoryListRow(
                    dir = dir,
                    isLoading = isLoading,
                    loadingFolderPath = loadingFolderPath,
                    isSelectionMode = isSelectionMode,
                    isSelected = dir.id in selectedFileIds,
                    desktopSelection = desktopSelection,
                    isRemoteTarget = isRemoteTarget,
                    sourceDeviceId = sourceDeviceId,
                    dragged = { draggedItems(dir, selectedFileIds, directories + files) },
                    onClick = { onDirectoryClick(dir) },
                    onLongClick = { onFileLongPress(dir) },
                    onSelectExclusive = { onFileSelectExclusive(dir) },
                    onToggleSelect = { onFileToggleSelect(dir) },
                    onExtendSelect = { onFileExtendSelect(dir) },
                    onActivate = { onDirectoryClick(dir) },
                    onCopy = { onCopyItem(dir) },
                    onSendToDevice = { onSendItemToDevice(dir) },
                    onDownload = { onDownloadItem(dir) },
                    details = details
                )
            }
            items(files, key = { "file-${it.id}" }) { file ->
                FileListRow(
                    file = file,
                    isSelectionMode = isSelectionMode,
                    isSelected = file.id in selectedFileIds,
                    desktopSelection = desktopSelection,
                    isRemoteTarget = isRemoteTarget,
                    sourceDeviceId = sourceDeviceId,
                    dragged = { draggedItems(file, selectedFileIds, directories + files) },
                    onClick = { onFileOpen(file) },
                    onLongClick = { onFileLongPress(file) },
                    onSelectExclusive = { onFileSelectExclusive(file) },
                    onToggleSelect = { onFileToggleSelect(file) },
                    onExtendSelect = { onFileExtendSelect(file) },
                    onActivate = { onFileActivate(file) },
                    onCopy = { onCopyItem(file) },
                    onSendToDevice = { onSendItemToDevice(file) },
                    onDownload = { onDownloadItem(file) },
                    details = details
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerGridContent(
    canNavigateUp: Boolean,
    directories: List<RemoteFileItem>,
    files: List<RemoteFileItem>,
    isEmpty: Boolean,
    emptyHint: String,
    isSelectionMode: Boolean,
    selectedFileIds: Set<String>,
    desktopSelection: Boolean,
    isRemoteTarget: Boolean,
    sourceDeviceId: String? = null,
    isLoading: Boolean = false,
    loadingFolderPath: String? = null,
    scrollMemory: ExplorerScrollMemory,
    listPadding: PaddingValues,
    modifier: Modifier,
    onNavigateUp: () -> Unit,
    onDirectoryClick: (RemoteFileItem) -> Unit,
    onFileOpen: (RemoteFileItem) -> Unit,
    onFileLongPress: (RemoteFileItem) -> Unit,
    onFileSelectExclusive: (RemoteFileItem) -> Unit,
    onFileToggleSelect: (RemoteFileItem) -> Unit,
    onFileExtendSelect: (RemoteFileItem) -> Unit,
    onFileActivate: (RemoteFileItem) -> Unit,
    onCopyItem: (RemoteFileItem) -> Unit,
    onSendItemToDevice: (RemoteFileItem) -> Unit,
    onDownloadItem: (RemoteFileItem) -> Unit
) {
    val jadedGrid = explorerInk().jadedGlyphs
    val gridGap = if (jadedGrid) 12.dp else 8.dp
    val gridSize by FileApexServices.settings.explorer.gridSize.collectAsState()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = gridSize.minCellDp.dp),
        state = rememberFolderGridState(scrollMemory, if (canNavigateUp) 1 else 0),
        modifier = modifier.listingDropChrome(),
        contentPadding = if (jadedGrid) {
            PaddingValues(
                start = 12.dp,
                top = 12.dp,
                end = 12.dp,
                bottom = maxOf(listPadding.calculateBottomPadding(), 12.dp)
            )
        } else {
            listPadding
        },
        horizontalArrangement = Arrangement.spacedBy(gridGap),
        verticalArrangement = Arrangement.spacedBy(gridGap)
    ) {
        if (canNavigateUp) {
            item(key = "parent", span = { GridItemSpan(maxLineSpan) }) {
                ParentRow(
                    onClick = onNavigateUp,
                    isLoading = isLoading && loadingFolderPath != null && !directories.any { pathsEqual(it.absolutePath, loadingFolderPath) }
                )
            }
        }
        if (isEmpty) {
            item(key = "content-empty", span = { GridItemSpan(maxLineSpan) }) {
                EmptyHint(emptyHint)
            }
        }
        items(directories, key = { "gdir-${it.id}" }) { dir ->
            ExplorerGridCell(
                item = dir,
                subtitle = ExplorerItemLabels.subtitle(dir, "", ExplorerItemLabels.modified(dir.lastModified, compact = true), com.fileapex.i18n.AppI18n.t("folder"), rememberFolderItemCount(dir, isRemoteTarget)),
                isLoading = isLoading,
                loadingFolderPath = loadingFolderPath,
                isSelectionMode = isSelectionMode,
                isSelected = dir.id in selectedFileIds,
                desktopSelection = desktopSelection,
                isRemoteTarget = isRemoteTarget,
                sourceDeviceId = sourceDeviceId,
                dragged = { draggedItems(dir, selectedFileIds, directories + files) },
                onClick = { onDirectoryClick(dir) },
                onLongClick = { onFileLongPress(dir) },
                onSelectExclusive = { onFileSelectExclusive(dir) },
                onToggleSelect = { onFileToggleSelect(dir) },
                onExtendSelect = { onFileExtendSelect(dir) },
                onActivate = { onDirectoryClick(dir) },
                onCopy = { onCopyItem(dir) },
                onSendToDevice = { onSendItemToDevice(dir) },
                onDownload = { onDownloadItem(dir) }
            )
        }
        items(files, key = { "gfile-${it.id}" }) { file ->
            ExplorerGridCell(
                item = file,
                subtitle = ExplorerItemLabels.subtitle(file, formatBytes(file.sizeBytes), ExplorerItemLabels.modified(file.lastModified, compact = true), ""),
                isSelectionMode = isSelectionMode,
                isSelected = file.id in selectedFileIds,
                desktopSelection = desktopSelection,
                isRemoteTarget = isRemoteTarget,
                sourceDeviceId = sourceDeviceId,
                dragged = { draggedItems(file, selectedFileIds, directories + files) },
                onClick = { onFileOpen(file) },
                onLongClick = { onFileLongPress(file) },
                onSelectExclusive = { onFileSelectExclusive(file) },
                onToggleSelect = { onFileToggleSelect(file) },
                onExtendSelect = { onFileExtendSelect(file) },
                onActivate = { onFileActivate(file) },
                onCopy = { onCopyItem(file) },
                onSendToDevice = { onSendItemToDevice(file) },
                onDownload = { onDownloadItem(file) }
            )
        }
    }
}

@Composable
internal fun ParentRow(onClick: () -> Unit, isLoading: Boolean = false) {
    val ink = explorerInk()
    val compact = LocalCompactStackedSplit.current
    val parentDest = dropParentOf(LocalDropParentPath.current).orEmpty()
    val hot = dropTargetHot(parentDest)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 44.dp else 0.dp)
            .reportDropSpot(key = "up:$parentDest", destinationPath = parentDest)
            .dropDestinationFrame(hot)
            .background(if (hot) dropTargetTint() else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val iconSize = if (compact) 24.dp else 28.dp
        if (isLoading) {
            Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(if (compact) 16.dp else 22.dp),
                    strokeWidth = 2.dp,
                    color = ink.accent
                )
            }
        } else if (ink.jadedGlyphs) {
            JadedFolderGlyph(name = "..", modifier = Modifier.size(iconSize))
        } else {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = stringRes("up"),
                tint = ink.folderTint,
                modifier = Modifier.size(iconSize)
            )
        }
        Spacer(modifier = Modifier.width(if (compact) 8.dp else 12.dp))
        if (compact) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "..",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ink.title,
                    maxLines = 1
                )
                Text(
                    text = stringRes("up_one_folder"),
                    style = MaterialTheme.typography.bodySmall,
                    color = ink.muted,
                    maxLines = 1
                )
            }
        } else {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "..",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = ink.title,
                    maxLines = 1
                )
                Text(
                    text = stringRes("up_one_folder"),
                    style = MaterialTheme.typography.bodySmall,
                    color = ink.muted
                )
            }
        }
    }
    HorizontalDivider(color = if (ink.jadedGlyphs) Color.White.copy(alpha = 0.08f) else ink.divider)
}

@Composable
internal fun EmptyHint(text: String) {
    EmptyState(icon = Icons.Filled.FolderOpen, title = text, modifier = Modifier.padding(vertical = 24.dp))
}

/** Starts where the shown folder was left and records the place when the listing moves to another folder or layout. */
@Composable
private fun rememberFolderListState(memory: ExplorerScrollMemory, rowsAbove: Int): LazyListState {
    // The drop parent is the folder this listing shows.
    val path = LocalDropParentPath.current
    val state = remember(path) { memory.restore(path, rowsAbove).let { LazyListState(it.index, it.offset) } }
    KeepFolderPosition(memory, path, state) { ExplorerScrollMemory.Position(state.firstVisibleItemIndex - rowsAbove, state.firstVisibleItemScrollOffset) }
    return state
}

@Composable
private fun rememberFolderGridState(memory: ExplorerScrollMemory, rowsAbove: Int): LazyGridState {
    val path = LocalDropParentPath.current
    val state = remember(path) { memory.restore(path, rowsAbove).let { LazyGridState(it.index, it.offset) } }
    KeepFolderPosition(memory, path, state) { ExplorerScrollMemory.Position(state.firstVisibleItemIndex - rowsAbove, state.firstVisibleItemScrollOffset) }
    return state
}

@Composable
private fun KeepFolderPosition(memory: ExplorerScrollMemory, path: String, state: Any, position: () -> ExplorerScrollMemory.Position) {
    val current by rememberUpdatedState(position)
    DisposableEffect(state) {
        val read = { current() }
        memory.show(path, read)
        onDispose { memory.leave(path, read) }
    }
}
