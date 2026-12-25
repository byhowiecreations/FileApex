package com.fileapex.ui.adaptive.simple

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.i18n.stringRes
import com.fileapex.platform.OnboardingPermissionStep
import com.fileapex.platform.PlatformFeatures
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.DevicesViewModel
import com.fileapex.presentation.ExplorerSplitSession
import com.fileapex.ui.ExplorerHeaderCommands
import com.fileapex.ui.FileExplorerScreen
import com.fileapex.ui.LocalExplorerItemInspector
import com.fileapex.ui.SettingsDeepLink
import com.fileapex.ui.adaptive.SimpleDestination
import com.fileapex.ui.adaptive.SimpleLocateCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The box for dropped files, only where files can be dropped. */
private fun dropBox(content: @Composable (Modifier, Boolean) -> Unit): (@Composable (Modifier, Boolean) -> Unit)? =
    content.takeIf { PlatformFeatures.dragGestures(currentPlatformLabel()) }

@Composable
internal fun SimpleDestinationContent(
    destination: SimpleDestination,
    devicesViewModel: DevicesViewModel,
    rows: List<DeviceListRow>,
    active: DeviceListRow?,
    browseTarget: BrowseTarget?,
    onBrowseTargetChange: (BrowseTarget?) -> Unit,
    secondaryTarget: BrowseTarget?,
    splitSession: ExplorerSplitSession,
    isConnecting: Boolean,
    onboardingSteps: List<OnboardingPermissionStep>,
    hasStoragePermission: Boolean,
    isWide: Boolean,
    noDeviceMessage: String,
    scope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    onRequestStoragePermission: () -> Unit,
    onAddDevice: () -> Unit,
    onJoinDevice: () -> Unit,
    onGoTo: (SimpleDestination) -> Unit,
    onOpenSplitView: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenDeviceDetails: (String) -> Unit,
    onRingDevice: (DeviceListRow) -> Unit,
    onOpenDevices: () -> Unit,
    onMenuAnchor: (Rect) -> Unit,
    onSettingsDeepLinkChange: (SettingsDeepLink?) -> Unit,
    onExplorerRefreshChanged: (Boolean, () -> Unit) -> Unit,
    onExplorerCommandsChanged: (ExplorerHeaderCommands?) -> Unit,
    onInspectFile: (SimpleInspectedFile) -> Unit,
    settingsDeepLink: SettingsDeepLink?,
    settingsContent: @Composable (deepLink: SettingsDeepLink?, onDeepLinkConsumed: () -> Unit) -> Unit
) {
    CompositionLocalProvider(
        LocalExplorerItemInspector provides { item, isRemote, target, photosAlbum, sendToPeer ->
            onInspectFile(SimpleInspectedFile(item, isRemote, target, photosAlbum, sendToPeer))
        }
    ) {
        when (destination) {
            SimpleDestination.Home -> Box(modifier = Modifier.fillMaxSize()) {
                SimpleOverview(
                    devicesViewModel = devicesViewModel,
                    rows = rows,
                    active = active,
                    onboardingSteps = onboardingSteps,
                    hasStoragePermission = hasStoragePermission,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onAddDevice = onAddDevice,
                    onJoinDevice = onJoinDevice,
                    onBrowseDevice = { onGoTo(SimpleDestination.Browse) },
                    onOpenSplitView = onOpenSplitView,
                    onOpenBulletinBoard = onOpenNotes,
                    onOpenDeviceDetails = { active?.deviceId?.let(onOpenDeviceDetails) },
                    onLocateDevice = {
                        val target = active?.takeIf { it.online }
                        if (target == null) scope.launch { snackbarHostState.showSnackbar(noDeviceMessage) } else onRingDevice(target)
                    },
                    onOpenBackgroundSetup = {
                        onSettingsDeepLinkChange(SettingsDeepLink.OnboardingPermissions)
                        onGoTo(SimpleDestination.Settings)
                    },
                    onFilesDropped = { paths ->
                        val device = active?.takeIf { it.online }
                        if (device == null) scope.launch { snackbarHostState.showSnackbar(noDeviceMessage) }
                        else devicesViewModel.sendDroppedLocalFiles(device.deviceId, paths)
                    },
                    onDevicesAnchor = onMenuAnchor,
                    onOpenDevices = onOpenDevices,
                    onSendClipboard = devicesViewModel::sendClipboardNow,
                    onOpenStorageTools = {
                        LocalExplorerOpenToolsSignal.requestOpenIfPermitted(hasStoragePermission)
                        onGoTo(SimpleDestination.LocalFiles)
                    },
                    onOpenBackupSettings = {
                        onSettingsDeepLinkChange(SettingsDeepLink.BackupSync)
                        onGoTo(SimpleDestination.Settings)
                    }
                )
                SimpleLocateCard(modifier = Modifier.align(Alignment.TopEnd).padding(16.dp))
            }
            SimpleDestination.LocalFiles -> FileExplorerScreen(
                target = devicesViewModel.thisDeviceTarget(),
                onBack = { onGoTo(SimpleDestination.Home) },
                titleOverride = stringRes("local_files"),
                layoutExpanded = isWide,
                onRegisterRefresh = onExplorerRefreshChanged,
                onRegisterHeaderCommands = onExplorerCommandsChanged,
                hostSplit = false,
                showTopBar = false,
                onDropBoxFiles = { paths ->
                    val device = active
                    if (device == null) scope.launch { snackbarHostState.showSnackbar(noDeviceMessage) }
                    else devicesViewModel.sendDroppedLocalFiles(device.deviceId, paths)
                },
                secondaryTarget = secondaryTarget,
                readyDevices = rows.filter { it.online },
                onSelectSecondaryLocal = splitSession::selectLocal,
                onSelectSecondaryDevice = { deviceId -> devicesViewModel.openDeviceOrExplain(deviceId) { splitSession.select(it) } },
                filterBarLeading = dropBox { dropModifier, compact ->
                    SimpleDropBox(
                        label = stringRes("simple_drop_send_to", active?.deviceName.orEmpty()),
                        enabled = active != null,
                        compact = compact,
                        modifier = dropModifier,
                        onFiles = { paths ->
                            val device = active
                            if (device == null) scope.launch { snackbarHostState.showSnackbar(noDeviceMessage) }
                            else devicesViewModel.sendDroppedLocalFiles(device.deviceId, paths)
                        }
                    )
                }
            )
            SimpleDestination.Browse -> {
                val target = browseTarget
                if (target == null) {
                    SimpleRemoteFilesPlaceholder(
                        state = SimpleRemoteFilesPolicy.of(active, rows.size, isConnecting),
                        onAddDevice = onAddDevice,
                        onRetry = { active?.let { devicesViewModel.openDeviceOrExplain(it.deviceId) { opened -> onBrowseTargetChange(opened) } } },
                        onSwitchDevice = onOpenDevices
                    )
                } else {
                    FileExplorerScreen(
                        target = target,
                        onBack = { onGoTo(SimpleDestination.Home) },
                        layoutExpanded = isWide,
                        onRegisterRefresh = onExplorerRefreshChanged,
                        onRegisterHeaderCommands = onExplorerCommandsChanged,
                        showTopBar = false,
                        secondaryTarget = secondaryTarget,
                        readyDevices = rows.filter { it.online },
                        onSelectSecondaryLocal = splitSession::selectLocal,
                        onSelectSecondaryDevice = { deviceId -> devicesViewModel.openDeviceOrExplain(deviceId) { splitSession.select(it) } },
                        onSwitchPrimaryPeer = onOpenDevices,
                        onDropBoxFiles = { paths -> devicesViewModel.sendDroppedLocalFiles(LocalIdentity.LOCAL_DEVICE_ID, paths) },
                        filterBarLeading = dropBox { dropModifier, compact ->
                            SimpleDropBox(
                                label = stringRes("simple_drop_save_here"),
                                enabled = true,
                                compact = compact,
                                modifier = dropModifier,
                                onFiles = { paths -> devicesViewModel.sendDroppedLocalFiles(LocalIdentity.LOCAL_DEVICE_ID, paths) }
                            )
                        }
                    )
                }
            }
            SimpleDestination.Info -> SimpleInfo(devicesViewModel = devicesViewModel, active = active)
            SimpleDestination.Settings -> settingsContent(settingsDeepLink) {}
        }
    }
}
