package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import com.fileapex.di.FileApexServices
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.installLocalPackage
import com.fileapex.presentation.BrowseTarget
import com.fileapex.update.ApkInstallPolicy
import com.fileapex.update.ApkInstallRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import com.fileapex.i18n.stringRes
import com.fileapex.platform.isDesktopHost
import com.fileapex.platform.systemFileManagerLabelKey

internal object ExplorerSelectionBarPolicy {
    fun showDelete(selectedCount: Int, isPicker: Boolean, isDemo: Boolean, readOnly: Boolean = false): Boolean =
        selectedCount > 0 && !isPicker && !isDemo && !readOnly

    /** Another device has no move-to-folder menu, so cut and paste is how its items move. */
    fun showCut(selectedCount: Int, isRemote: Boolean, isPicker: Boolean, readOnly: Boolean = false): Boolean =
        selectedCount > 0 && isRemote && !isPicker && !readOnly

    /** One item is renamed from its own menu. */
    fun showRename(selectedCount: Int, isPicker: Boolean, isDemo: Boolean, readOnly: Boolean): Boolean =
        selectedCount > 1 && !isPicker && !isDemo && !readOnly

    fun showInvert(isDesktop: Boolean): Boolean = isDesktop

    fun title(selectedCount: Int): String = AppI18n.plural("selected_count", selectedCount)

    /** The one ticked package that Install applies to, or null when the selection is anything else. */
    fun installable(
        selectedIds: Set<String>,
        shown: List<RemoteFileItem>,
        isLocal: Boolean,
        isAndroid: Boolean,
        managedByStore: Boolean
    ): RemoteFileItem? {
        val only = selectedIds.singleOrNull() ?: return null
        val item = shown.firstOrNull { it.id == only && !it.isDirectory } ?: return null
        return item.takeIf { ApkInstallPolicy.route(it.name, isLocal, isAndroid, managedByStore) != ApkInstallRoute.None }
    }
}

enum class LocalFileAction { Move, Compress, Info, OpenWith, Share, ShowInFileManager, CopyPath }

/** What a local selection of [files] and [folders] can do on this platform; [readOnly] items are pictures of the iPhone library. */
internal object LocalFileActions {
    /** The actions that hand an item to the system rather than change it; shown in the item menu too. */
    val handoffs = setOf(LocalFileAction.OpenWith, LocalFileAction.Share, LocalFileAction.ShowInFileManager, LocalFileAction.CopyPath)

    fun available(isDesktop: Boolean, files: Int, folders: Int, movable: Boolean = true, readOnly: Boolean = false): Set<LocalFileAction> {
        val count = files + folders
        if (count == 0) return emptySet()
        return buildSet {
            if (movable && !readOnly) add(LocalFileAction.Move)
            if (!readOnly) add(LocalFileAction.Compress)
            add(LocalFileAction.Info)
            if (isDesktop && count == 1) {
                add(LocalFileAction.ShowInFileManager)
                add(LocalFileAction.CopyPath)
            }
            if (!isDesktop && folders == 0) {
                if (files == 1) add(LocalFileAction.OpenWith)
                add(LocalFileAction.Share)
            }
        }
    }

    /** The viewer shows one file; sharing it needs the file on this device and a system share sheet. */
    fun viewerCanShare(isDesktop: Boolean, isLocal: Boolean): Boolean =
        isLocal && LocalFileAction.Share in available(isDesktop, files = 1, folders = 0)

    fun labelKey(action: LocalFileAction): String = when (action) {
        LocalFileAction.Move -> "move_action"
        LocalFileAction.Compress -> "compress"
        LocalFileAction.Info -> "get_info"
        LocalFileAction.OpenWith -> "open_with"
        LocalFileAction.Share -> "share_action"
        LocalFileAction.CopyPath -> "copy_path"
        LocalFileAction.ShowInFileManager -> systemFileManagerLabelKey()
    }
}

/** The count of ticked items with Select all, and Invert on desktop; both act on what the list shows. */
@Composable
internal fun ExplorerScope.ExplorerSelectionStrip() {
    with(inputs) { with(frame) {
        if (!state.isSelectionMode) return
        val shown = visibleDirectories + visibleFiles
        val installScope = rememberCoroutineScope()
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = ExplorerSelectionBarPolicy.title(state.selectedFileIds.size),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            TextButton(onClick = { viewModel.selection.selectAll(shown) }, enabled = shown.isNotEmpty()) {
                Text(stringRes("select_all"))
            }
            val installable = ExplorerSelectionBarPolicy.installable(
                state.selectedFileIds, shown, isLocal = target is BrowseTarget.Local, isAndroid = !isDesktopHost(),
                managedByStore = FileApexServices.managedByStore
            )
            if (installable != null) {
                TextButton(onClick = { installScope.launch(Dispatchers.IO) { installLocalPackage(installable.absolutePath) } }) {
                    Text(stringRes("install"))
                }
            }
            if (ExplorerSelectionBarPolicy.showInvert(isDesktopHost())) {
                TextButton(onClick = { viewModel.selection.invertSelection(shown) }, enabled = shown.isNotEmpty()) {
                    Text(stringRes("invert_selection"))
                }
            }
            val selected = shown.filter { it.id in state.selectedFileIds }
            if (ExplorerSelectionBarPolicy.showRename(selected.size, isPicker = onPickFiles != null, isDemo = target is BrowseTarget.Demo, readOnly = selected.any { viewModel.browser.isInPhotos(it.absolutePath) })) {
                TextButton(onClick = { renameRequest = selected }) { Text(stringRes("rename")) }
            }
            if (target is BrowseTarget.Local) {
                ExplorerSelectionMoreMenu(selected, viewModel.mutations)
            }
        }
    } }
}
