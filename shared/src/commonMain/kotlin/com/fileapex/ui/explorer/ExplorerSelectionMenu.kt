package com.fileapex.ui.explorer

import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.platform.PlatformFeatures
import com.fileapex.platform.ExternalFolders
import com.fileapex.io.File
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.LocalEntriesSize
import com.fileapex.platform.PlatformClipboard
import com.fileapex.platform.isDesktopHost
import com.fileapex.platform.measureLocalEntries
import com.fileapex.platform.openLocalFileWith
import com.fileapex.platform.shareLocalFiles
import com.fileapex.platform.showInSystemFileManager
import com.fileapex.presentation.explorer.ExplorerMutationActions
import com.fileapex.ui.FolderPickerDialog
import com.fileapex.ui.KeptWhile
import com.fileapex.ui.formatBytes
import com.fileapex.ui.rememberKept
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** The selection strip's More menu for local items: [LocalFileActions] for what is ticked. */
@Composable
internal fun ExplorerSelectionMoreMenu(selected: List<RemoteFileItem>, mutations: ExplorerMutationActions) {
    val actions = LocalFileActions.available(
        isDesktop = isDesktopHost(),
        files = selected.count { !it.isDirectory },
        folders = selected.count { it.isDirectory },
        movable = PlatformFeatures.movesLocalFiles(currentPlatformLabel()),
        readOnly = selected.any { ExternalFolders.isInPhotos(it.absolutePath) }
    )
    if (actions.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var moving by rememberKept("selection-move") { mutableStateOf(false) }
    var measuring by rememberKept("selection-info") { mutableStateOf<List<String>?>(null) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringRes("more_actions"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LocalFileAction.entries.filter { it in actions }.forEach { action ->
                DropdownMenuItem(
                    text = { Text(stringRes(LocalFileActions.labelKey(action))) },
                    onClick = {
                        open = false
                        when (action) {
                            LocalFileAction.Move -> moving = true
                            LocalFileAction.Compress -> mutations.compressSelected()
                            LocalFileAction.Info -> measuring = selected.map { it.absolutePath }
                            else -> runLocalHandoff(action, selected)
                        }
                    }
                )
            }
        }
    }
    KeptWhile("selection-move-dialog", moving.takeIf { it }) {
        if (moving) {
            MoveToFolderDialog(selected.first(), AppI18n.plural("items_count", selected.size), onDismiss = { moving = false }, mutations::moveSelected)
        }
    }
    measuring?.let { paths -> SelectionInfoDialog(paths) { measuring = null } }
}

/** Picks where [what] goes, starting in the folder [first] is in. */
@Composable
internal fun MoveToFolderDialog(first: RemoteFileItem, what: String, onDismiss: () -> Unit, onMove: (String) -> Unit) {
    FolderPickerDialog(
        startPath = first.absolutePath.substringBeforeLast('/'),
        title = stringRes("move_to_title", what),
        confirmLabel = stringRes("move_here"),
        onPick = { destination ->
            onDismiss()
            onMove(destination)
        },
        onDismiss = onDismiss
    )
}

/** Open with, Share, Show in the file manager and Copy path: they hand items to the system and change nothing. */
internal fun runLocalHandoff(action: LocalFileAction, items: List<RemoteFileItem>) {
    val first = items.firstOrNull() ?: return
    when (action) {
        LocalFileAction.OpenWith -> openLocalFileWith(first.absolutePath)
        LocalFileAction.Share -> shareLocalFiles(items.map { it.absolutePath })
        LocalFileAction.ShowInFileManager -> showInSystemFileManager(first.absolutePath)
        LocalFileAction.CopyPath -> PlatformClipboard.setSystemClipboardText(first.absolutePath)
        LocalFileAction.Move, LocalFileAction.Compress, LocalFileAction.Info -> Unit
    }
}

/** File and folder counts and total size of a selection, folders walked off the main thread. */
@Composable
private fun SelectionInfoDialog(paths: List<String>, onClose: () -> Unit) {
    var size by remember(paths) { mutableStateOf<LocalEntriesSize?>(null) }
    LaunchedEffect(paths) {
        size = withContext(Dispatchers.IO) {
            cancellableCatching("ExplorerSelectionMenu measure") { measureLocalEntries(paths) }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringRes("selection_info_title")) },
        text = {
            Text(
                size?.let { measured ->
                    listOf(
                        AppI18n.plural("files_count", measured.files),
                        AppI18n.plural("folders_count", measured.folders),
                        formatBytes(measured.bytes)
                    ).joinToString("\n")
                } ?: stringRes("checksum_calculating")
            )
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringRes("close")) } }
    )
}
