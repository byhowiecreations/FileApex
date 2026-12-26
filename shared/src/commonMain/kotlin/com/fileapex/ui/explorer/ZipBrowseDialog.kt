package com.fileapex.ui.explorer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.data.files.ZipItem
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.stringRes
import com.fileapex.platform.DownloadsPaths
import com.fileapex.platform.openLocalFile
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.explorer.ZipBrowse
import com.fileapex.ui.ExplorerEntryIcons
import com.fileapex.ui.ExplorerIcon
import com.fileapex.ui.explorerIcon
import com.fileapex.ui.formatBytes

/** What is in a zip, folder by folder, with Save for single files. Closing stops a save that still runs. */
@Composable
internal fun ZipBrowseDialog(item: RemoteFileItem, target: BrowseTarget?, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val zip = remember(item.id) { ZipBrowse.of(item, target, scope) }
    LaunchedEffect(zip) { zip.load() }
    val state by zip.state.collectAsState()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.folder.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { zip.open("") }) { Text(stringRes("zip_top")) }
                        TextButton(onClick = zip::up) { Text(stringRes("up")) }
                    }
                    Text(state.folder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!state.loading && state.error == null && state.shown.isEmpty()) Text(stringRes("folder_empty"))
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(state.shown, key = { it.path }) { entry ->
                        ZipRow(entry, saving = state.saving?.takeIf { it.first == entry.path }?.second, busy = state.saving != null, onOpen = { zip.open(entry.path) }, onSave = { zip.save(entry) })
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.savedPath?.let { Text(stringRes("zip_saved", DownloadsPaths.displayPath(it))) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringRes("close")) } },
        dismissButton = { state.savedPath?.let { path -> TextButton(onClick = { openLocalFile(path) }) { Text(stringRes("open")) } } }
    )
}

@Composable
private fun ZipRow(entry: ZipItem, saving: Float?, busy: Boolean, onOpen: () -> Unit, onSave: () -> Unit) {
    Column(if (entry.isFolder) Modifier.fillMaxWidth().clickable(onClick = onOpen) else Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                if (entry.isFolder) explorerIcon(ExplorerIcon.Folder) else ExplorerEntryIcons.iconForFile(entry.name, ""),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                if (!entry.isFolder) {
                    val size = formatBytes(entry.sizeBytes)
                    Text(
                        if (entry.locked) "$size, ${stringRes("zip_locked")}" else size,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!entry.isFolder && !entry.locked) TextButton(onClick = onSave, enabled = !busy) { Text(stringRes("zip_take_out")) }
        }
        if (saving != null) LinearProgressIndicator(progress = { saving }, modifier = Modifier.fillMaxWidth())
    }
}
