package com.fileapex.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.SharingSettingsStore
import com.fileapex.i18n.stringRes
import com.fileapex.platform.ReceiveFolder
import com.fileapex.platform.StorageCategory
import com.fileapex.ui.FolderPickerDialog
import com.fileapex.ui.KeptWhile
import com.fileapex.ui.label
import com.fileapex.ui.rememberKept

/** One row per file type: where received files of that type go, whichever device sent them. */
@Composable
internal fun ReceiveTypeFolders(sharing: SharingSettingsStore) {
    val folders by sharing.receiveTypeFolders.collectAsState()
    val mediaToDcim by sharing.saveMediaToDcim.collectAsState()
    var picking by rememberKept("type-pick") { mutableStateOf<StorageCategory?>(null) }
    Column {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = stringRes("receive_types"),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = stringRes("receive_types_desc"),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        for (type in StorageCategory.entries) {
            val chosen = folders[type]
            val inGallery = mediaToDcim && (type == StorageCategory.Images || type == StorageCategory.Videos)
            ListItem(
                modifier = Modifier.clickable { picking = type },
                headlineContent = { Text(type.label(), softWrap = true) },
                supportingContent = {
                    Text(
                        when {
                            chosen == null -> if (inGallery) "DCIM/FileApex" else stringRes("receive_type_default")
                            ReceiveFolder.usable(chosen) -> chosen
                            else -> stringRes("receive_type_missing", chosen)
                        },
                        softWrap = true
                    )
                },
                trailingContent = {
                    if (chosen == null) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null)
                    } else {
                        IconButton(onClick = { sharing.setReceiveTypeFolder(type, "") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringRes("receive_type_clear"))
                        }
                    }
                }
            )
        }
    }
    KeptWhile("type-picker", picking) {
        picking?.let { type ->
            FolderPickerDialog(
                startPath = folders[type].orEmpty(),
                title = stringRes("receive_type_choose", type.label()),
                confirmLabel = stringRes("receive_folder_use"),
                onPick = { path ->
                    sharing.setReceiveTypeFolder(type, path)
                    picking = null
                },
                onDismiss = { picking = null }
            )
        }
    }
}
