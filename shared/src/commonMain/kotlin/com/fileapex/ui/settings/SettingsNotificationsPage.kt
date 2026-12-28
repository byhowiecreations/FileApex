package com.fileapex.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.fileapex.di.FileApexServices
import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.i18n.stringRes
import com.fileapex.platform.PlatformFeatures
import com.fileapex.notice.NoticeCoordinator
import com.fileapex.platform.openSystemNotificationSettings
import com.fileapex.platform.supportsDevicePopups
import com.fileapex.platform.systemNotificationsBlocked
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.presentation.SettingsUiState
import com.fileapex.push.ThisIphone
import com.fileapex.ui.SettingsScreenLayoutMode
import com.fileapex.ui.adaptive.FileApexPaneSectionHeader
import com.fileapex.ui.rememberKeptScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationsSettingsPage(
    state: SettingsUiState,
    layoutMode: SettingsScreenLayoutMode,
    onBack: () -> Unit,
    onToggleFileTransferNotifications: (Boolean) -> Unit,
    onToggleNotesNotifications: (Boolean) -> Unit,
    onToggleDriveRelayNotifications: (Boolean) -> Unit,
    onToggleLiveTransferCapsule: (Boolean) -> Unit,
    onOpenBroadcastNotifications: () -> Unit
) {
    val driveRelayReady = state.googleDriveRelayEnabled
    SettingsPageShell(
        title = stringRes("notifications"),
        layoutMode = layoutMode,
        onBack = onBack
    ) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberKeptScroll())
        ) {
            FileApexPaneSectionHeader(title = stringRes("notifications"))

            SystemNotificationsOffRow()

            val noticesOn by FileApexServices.settings.noticeSettings.enabled.collectAsState()
            ListItem(
                headlineContent = { Text(stringRes("notice_settings_title"), softWrap = true) },
                supportingContent = { Text(stringRes("notice_settings_summary"), softWrap = true) },
                trailingContent = {
                    Switch(checked = noticesOn, onCheckedChange = NoticeCoordinator::setEnabledByUser)
                }
            )
            HorizontalDivider()

            ListItem(
                headlineContent = { Text(stringRes("bulletin_board"), softWrap = true) },
                supportingContent = {
                    Text(stringRes("bulletin_board_notif_desc"), softWrap = true)
                },
                trailingContent = {
                    Switch(
                        checked = state.notesNotificationsEnabled,
                        onCheckedChange = onToggleNotesNotifications
                    )
                }
            )
            WatchAppRow()

            if (!com.fileapex.di.FileApexServices.isFdroidBuild) {
                HorizontalDivider()

                ListItem(
                    headlineContent = { Text(stringRes("drive_relay"), softWrap = true) },
                    supportingContent = {
                        Text(
                            if (driveRelayReady) {
                                stringRes("drive_relay_notif_desc")
                            } else {
                                stringRes("drive_relay_notif_off")
                            },
                            softWrap = true
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = driveRelayReady && state.driveRelayNotificationsEnabled,
                            onCheckedChange = onToggleDriveRelayNotifications,
                            enabled = driveRelayReady
                        )
                    }
                )
            }

            HorizontalDivider()

            ListItem(
                headlineContent = { Text(stringRes("file_transfer"), softWrap = true) },
                supportingContent = {
                    Text(stringRes("file_transfer_notif_desc"), softWrap = true)
                },
                trailingContent = {
                    Switch(
                        checked = state.fileTransferNotificationsEnabled,
                        onCheckedChange = onToggleFileTransferNotifications
                    )
                }
            )

            if (!usesDesktopFileSelection() && state.fileTransferNotificationsEnabled) {
                ListItem(
                    modifier = Modifier.padding(start = 16.dp),
                    headlineContent = { Text(stringRes("live_activity"), softWrap = true) },
                    supportingContent = {
                        Text(stringRes(PlatformFeatures.liveActivityTextKey(currentPlatformLabel())), softWrap = true)
                    },
                    trailingContent = {
                        Switch(
                            checked = state.fileTransferNotificationsEnabled &&
                                state.liveTransferCapsuleEnabled,
                            onCheckedChange = onToggleLiveTransferCapsule,
                            enabled = state.fileTransferNotificationsEnabled
                        )
                    }
                )
            }

            if (supportsDevicePopups() && com.fileapex.domain.notifications.NotificationSyncFeature.ENABLED) {
                val popups by com.fileapex.di.FileApexServices.settings.notifications.devicePopups.collectAsState()
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text(stringRes("device_popups"), softWrap = true) },
                    supportingContent = { Text(stringRes("device_popups_desc"), softWrap = true) },
                    trailingContent = {
                        Switch(
                            checked = popups,
                            onCheckedChange = com.fileapex.di.FileApexServices.settings.notifications::setDevicePopups
                        )
                    }
                )
            }

            if (com.fileapex.domain.peer.PeerPlatform.canShareNotifications(com.fileapex.cloud.currentPlatformLabel()) && com.fileapex.domain.notifications.NotificationSyncFeature.ENABLED) {
                HorizontalDivider()
                SettingsNavItem(
                    title = stringRes("broadcast_notifications"),
                    subtitle = stringRes("broadcast_notifications_desc"),
                    onClick = onOpenBroadcastNotifications
                )
            }
        }
    }
}

/** Shown while the system's own settings keep every switch below from having an effect. Checked again when the window returns. */
@Composable
private fun SystemNotificationsOffRow() {
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    // An iPhone answers a moment after the app is back in front.
    val iphone by ThisIphone.address.collectAsState()
    val blocked by produceState(false, windowFocused, iphone) { value = withContext(Dispatchers.IO) { systemNotificationsBlocked() } }
    if (!blocked) return
    val scope = rememberCoroutineScope()
    val (title, text) = PlatformFeatures.notificationsOffTextKeys(currentPlatformLabel())
    ListItem(
        headlineContent = { Text(stringRes(title), softWrap = true, color = MaterialTheme.colorScheme.error) },
        supportingContent = { Text(stringRes(text), softWrap = true) },
        trailingContent = {
            TextButton(onClick = { scope.launch(Dispatchers.IO) { openSystemNotificationSettings() } }) { Text(stringRes("local_network_open_settings")) }
        }
    )
    HorizontalDivider()
}
