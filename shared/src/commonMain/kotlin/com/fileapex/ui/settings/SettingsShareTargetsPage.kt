package com.fileapex.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.ShareTargetOrder
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.stringRes
import com.fileapex.ui.SettingsScreenLayoutMode

@Composable
internal fun ShareTargetsSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    val sharing = FileApexServices.settings.sharing
    val order by sharing.shareTargetOrder.collectAsState()
    val devices by FileApexServices.deviceRepository.observeDevices().collectAsState(initial = emptyList())
    val byName = devices.sortedBy { it.deviceName.lowercase() }
    SettingsPageShell(title = stringRes("share_targets"), layoutMode = layoutMode, onBack = onBack) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringRes("share_targets_page_desc"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ListItem(
                headlineContent = { Text(stringRes("share_targets_automatic")) },
                supportingContent = { Text(stringRes("share_targets_automatic_desc")) },
                trailingContent = {
                    Switch(
                        checked = order == null,
                        onCheckedChange = { automatic ->
                            sharing.setShareTargetOrder(if (automatic) null else byName.map { it.deviceId })
                        }
                    )
                }
            )
            val chosen = order
            if (devices.isEmpty()) {
                Text(
                    text = stringRes("share_targets_none"),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            } else if (chosen != null) {
                val shown = ShareTargetOrder.arrange(chosen, byName) { it.deviceId }
                val shownIds = shown.map { it.deviceId }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSectionLabel(stringRes("share_targets_shown"))
                shown.forEachIndexed { index, device ->
                    ListItem(
                        headlineContent = { Text(device.deviceName) },
                        trailingContent = {
                            Row {
                                IconButton(
                                    enabled = index > 0,
                                    onClick = { sharing.setShareTargetOrder(ShareTargetOrder.move(shownIds, device.deviceId, -1)) }
                                ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringRes("share_targets_up")) }
                                IconButton(
                                    enabled = index < shown.lastIndex,
                                    onClick = { sharing.setShareTargetOrder(ShareTargetOrder.move(shownIds, device.deviceId, 1)) }
                                ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringRes("share_targets_down")) }
                                TextButton(onClick = { sharing.setShareTargetOrder(ShareTargetOrder.exclude(shownIds, device.deviceId)) }) {
                                    Text(stringRes("share_targets_hide"))
                                }
                            }
                        }
                    )
                }
                val hidden = byName.filter { it.deviceId !in shownIds }
                if (hidden.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    SettingsSectionLabel(stringRes("share_targets_hidden"))
                    hidden.forEach { device ->
                        ListItem(
                            headlineContent = { Text(device.deviceName) },
                            trailingContent = {
                                TextButton(onClick = { sharing.setShareTargetOrder(ShareTargetOrder.include(shownIds, device.deviceId)) }) {
                                    Text(stringRes("share_targets_show"))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
}
