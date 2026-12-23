package com.fileapex.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.SettingsUiState
import com.fileapex.ui.SettingsScreenLayoutMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompanionSettingsPage(
    state: SettingsUiState,
    layoutMode: SettingsScreenLayoutMode,
    onBack: () -> Unit,
    onChoose: (String) -> Unit
) {
    val peers = state.clipboardPeers.filter { !it.isRemoved }.distinctBy { it.deviceId }
    SettingsPageShell(
        title = stringRes("companion_device"),
        layoutMode = layoutMode,
        onBack = onBack
    ) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = stringRes("companion_device_subtitle"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(modifier = Modifier.selectableGroup()) {
                ClipboardShareModeRow(
                    title = stringRes("companion_follows_simple_home"),
                    subtitle = "",
                    selected = peers.none { it.deviceId == state.companionDeviceId },
                    onClick = { onChoose("") }
                )
                peers.forEach { peer ->
                    ClipboardShareModeRow(
                        title = peer.deviceName.ifBlank { stringRes("paired_device") },
                        subtitle = peer.platform.ifBlank { peer.os },
                        selected = peer.deviceId == state.companionDeviceId,
                        onClick = { onChoose(peer.deviceId) }
                    )
                }
            }
            if (peers.isEmpty()) {
                Text(
                    text = stringRes("no_paired_devices"),
                    modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (com.fileapex.platform.PlatformFeatures.dragGestures(com.fileapex.cloud.currentPlatformLabel())) TransferEffectsSection()
        }
    }
}
