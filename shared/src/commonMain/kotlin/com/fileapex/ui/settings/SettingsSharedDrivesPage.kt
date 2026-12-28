package com.fileapex.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import com.fileapex.ui.KeptWhile
import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.stringRes
import com.fileapex.platform.DownloadsPaths
import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.platform.PlatformFeatures
import com.fileapex.platform.ReceiveFolder
import com.fileapex.platform.localDeviceHardwareProfile
import com.fileapex.ui.FolderPickerDialog
import com.fileapex.ui.SettingsScreenLayoutMode

@Composable
internal fun sharedDrivesTitle(): String = stringRes(
    PlatformFeatures.sharedDrivesTitleKey(currentPlatformLabel()),
    PlatformFeatures.appleDeviceName(localDeviceHardwareProfile().deviceModel)
)

internal fun sharedDrivesSubtitle(): String =
    if (PlatformFeatures.offersSharingOtherDrives(currentPlatformLabel())) {
        com.fileapex.i18n.AppI18n.t(if (FileApexServices.settings.sharing.shareOtherDrives.value) "on" else "off")
    } else {
        DownloadsPaths.displayLabel()
    }

@Composable
internal fun SharedDrivesSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    val settings = FileApexServices.settings
    val platform = currentPlatformLabel()
    val enabled by settings.sharing.shareOtherDrives.collectAsState()
    val toPhotos by settings.sharing.saveMediaToPhotos.collectAsState()
    val photosShared by settings.sharing.sharePhotos.collectAsState()
    val chosen by settings.sharing.receiveFolder.collectAsState()
    val mediaToDcim by settings.sharing.saveMediaToDcim.collectAsState()
    var picking by rememberKept("receive-pick") { mutableStateOf(false) }
    var asking by rememberKept("receive-ask") { mutableStateOf<String?>(null) }
    SettingsPageShell(title = sharedDrivesTitle(), layoutMode = layoutMode, onBack = onBack) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberKeptScroll())
                .padding(bottom = 24.dp)
        ) {
            if (PlatformFeatures.offersSharingOtherDrives(platform)) {
                ListItem(
                    headlineContent = { Text(stringRes(PlatformFeatures.sharedDrivesSwitchKey(platform)), softWrap = true) },
                    supportingContent = { Text(stringRes(PlatformFeatures.sharedDrivesDescKey(platform)), softWrap = true) },
                    trailingContent = { Switch(checked = enabled, onCheckedChange = settings.sharing::setShareOtherDrives) }
                )
                Text(
                    text = stringRes("shared_drives_delete_note"),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
            }
            if (PlatformFeatures.savesReceivedMediaToPhotos(platform)) {
                ListItem(
                    headlineContent = { Text(stringRes("save_media_to_photos"), softWrap = true) },
                    supportingContent = { Text(stringRes("save_media_to_photos_desc"), softWrap = true) },
                    trailingContent = { Switch(checked = toPhotos, onCheckedChange = settings.sharing::setSaveMediaToPhotos) }
                )
                ListItem(
                    headlineContent = { Text(stringRes("share_photos_switch"), softWrap = true) },
                    supportingContent = { Text(stringRes("share_photos_desc"), softWrap = true) },
                    trailingContent = { Switch(checked = photosShared, onCheckedChange = settings.sharing::setSharePhotos) }
                )
                val photoAccess = com.fileapex.platform.ExternalFolders.access
                if (photoAccess != null) {
                    var cleared by remember { mutableStateOf(0) }
                    val cacheBytes by produceState(0L, cleared) { value = withContext(Dispatchers.IO) { photoAccess.cacheBytes() } }
                    ListItem(
                        headlineContent = { Text(stringRes("clear_cache"), softWrap = true) },
                        supportingContent = { Text(stringRes("clear_cache_desc", com.fileapex.platform.formatHostFileSize(cacheBytes)), softWrap = true) },
                        trailingContent = {
                            TextButton(onClick = { photoAccess.clearCache(); cleared++ }, enabled = cacheBytes > 0L) { Text(stringRes("clear_cache")) }
                        }
                    )
                }
            }
            if (PlatformFeatures.choosesReceiveFolder(platform)) {
                ReceiveFolderRow(chosen, onPick = { picking = true })
                if (chosen.isNotBlank()) {
                    TextButton(onClick = { settings.sharing.setReceiveFolder("") }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringRes("receive_folder_reset")) }
                }
            }
            if (PlatformFeatures.savesReceivedMediaToDcim(platform)) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                ListItem(
                    headlineContent = { Text(stringRes("save_media_to_dcim"), softWrap = true) },
                    supportingContent = {
                        Text(
                            stringRes(if (mediaToDcim) "save_media_to_dcim_desc_on" else "save_media_to_dcim_desc_off"),
                            softWrap = true
                        )
                    },
                    trailingContent = { Switch(checked = mediaToDcim, onCheckedChange = settings.sharing::setSaveMediaToDcim) }
                )
            }
            if (PlatformFeatures.choosesReceiveFolder(platform)) ReceiveTypeFolders(settings.sharing)
        }
    }
    KeptWhile("receive-picker", picking.takeIf { it }) {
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

@Composable
private fun ReceiveFolderRow(chosen: String, onPick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPick)
            .padding(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringRes("receive_folder"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                softWrap = true
            )
            Text(
                text = stringRes(
                    if (chosen.isBlank() || ReceiveFolder.usable(chosen)) "receive_folder_desc" else "receive_folder_missing",
                    DownloadsPaths.displayLabel()
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = true
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Box(modifier = Modifier.width(52.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Filled.FolderOpen,
                contentDescription = stringRes("receive_folder_choose"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
        }
    }
}
