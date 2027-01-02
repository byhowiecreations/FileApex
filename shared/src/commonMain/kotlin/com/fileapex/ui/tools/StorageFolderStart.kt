package com.fileapex.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.stringRes
import com.fileapex.platform.appCacheToolsSupported
import com.fileapex.platform.defaultStorageRoot
import com.fileapex.platform.listStorageVolumes
import com.fileapex.ui.ExplorerIcon
import com.fileapex.ui.FolderPickerDialog
import com.fileapex.ui.KeptWhile
import com.fileapex.ui.RingUsed
import com.fileapex.ui.explorerIcon
import com.fileapex.ui.rememberKept
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** The first page of Tools on a computer: a folder is read only after a tap. [filesRead] is null while nothing runs. */
@Composable
internal fun StorageFolderStart(
    startFolder: String,
    filesRead: Int?,
    onScan: (String) -> Unit,
    onCancel: () -> Unit,
    onOpenAppCaches: (() -> Unit)? = null,
) {
    val modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    if (filesRead != null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringRes("storage_files_read", filesRead))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = onCancel) { Text(stringRes("cancel")) }
        }
        return
    }
    val volumes by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { listStorageVolumes().map { it.path } } }
    var picking by rememberKept("scan-pick") { mutableStateOf(false) }
    val home = remember { defaultStorageRoot() }
    Column(modifier) {
        Text(stringRes("storage_pick_folder"), style = MaterialTheme.typography.titleMedium)
        Text(stringRes("storage_scan_folder"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        (listOf(startFolder, home) + volumes).filter { it.isNotBlank() }.distinct().forEach { path -> FolderChoice(path) { onScan(path) } }
        FolderChoice(stringRes("storage_scan_other")) { picking = true }
        if (onOpenAppCaches != null && appCacheToolsSupported()) {
            ActionChoice(ExplorerIcon.AppCaches, stringRes("storage_app_caches"), onOpenAppCaches)
        }
    }
    KeptWhile("scan-picker", picking.takeIf { it }) {
        if (picking) {
            FolderPickerDialog(
                startPath = startFolder,
                title = stringRes("storage_pick_folder"),
                confirmLabel = stringRes("receive_folder_use"),
                onPick = { picking = false; onScan(it) },
                onDismiss = { picking = false }
            )
        }
    }
}

@Composable
private fun FolderChoice(label: String, onClick: () -> Unit) = ActionChoice(ExplorerIcon.Folder, label, onClick)

@Composable
private fun ActionChoice(icon: ExplorerIcon, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(explorerIcon(icon), contentDescription = null, tint = RingUsed, modifier = Modifier.size(24.dp))
        Text(label)
    }
}
