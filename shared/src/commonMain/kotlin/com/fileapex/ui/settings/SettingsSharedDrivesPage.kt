package com.fileapex.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.stringRes
import com.fileapex.platform.DownloadsPaths
import com.fileapex.platform.ReceiveFolder
import com.fileapex.ui.FolderPickerDialog
import com.fileapex.ui.SettingsScreenLayoutMode

internal fun sharedDrivesSubtitle(): String =
    com.fileapex.i18n.AppI18n.t(if (FileApexServices.settings.sharing.shareOtherDrives.value) "on" else "off")

@Composable
internal fun SharedDrivesSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    val settings = FileApexServices.settings
    val enabled by settings.sharing.shareOtherDrives.collectAsState()
    val chosen by settings.sharing.receiveFolder.collectAsState()
    var picking by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    SettingsPageShell(title = stringRes("shared_drives"), layoutMode = layoutMode, onBack = onBack) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            ListItem(
                headlineContent = { Text(stringRes("shared_drives_switch"), softWrap = true) },
                supportingContent = { Text(stringRes("shared_drives_desc"), softWrap = true) },
                trailingContent = { Switch(checked = enabled, onCheckedChange = settings.sharing::setShareOtherDrives) }
            )
            Text(
                text = stringRes("shared_drives_delete_note"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringRes("receive_folder"), softWrap = true) },
                supportingContent = {
                    Text(
                        stringRes(
                            if (chosen.isBlank() || ReceiveFolder.usable(chosen)) "receive_folder_desc" else "receive_folder_missing",
                            DownloadsPaths.displayLabel()
                        ),
                        softWrap = true
                    )
                }
            )
            TextButton(onClick = { picking = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringRes("receive_folder_choose")) }
            if (chosen.isNotBlank()) {
                TextButton(onClick = { settings.sharing.setReceiveFolder("") }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringRes("receive_folder_reset")) }
            }
        }
    }
    if (picking) {
        FolderPickerDialog(
            startPath = chosen,
            title = stringRes("receive_folder_choose"),
            confirmLabel = stringRes("receive_folder_use"),
            onPick = { path ->
                picking = false
                asking = path
            },
            onDismiss = { picking = false }
        )
    }
    asking?.let { path ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringRes("receive_folder_ask")) },
            text = { Text(path, softWrap = true) },
            confirmButton = {
                TextButton(onClick = { settings.sharing.setReceiveFolder(path, inSubfolder = true); asking = null }) {
                    Text(stringRes("receive_folder_ask_subfolder"))
                }
            },
            dismissButton = {
                TextButton(onClick = { settings.sharing.setReceiveFolder(path, inSubfolder = false); asking = null }) {
                    Text(stringRes("receive_folder_ask_direct"))
                }
            }
        )
    }
}
