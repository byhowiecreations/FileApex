package com.fileapex.ui.adaptive.simple

import com.fileapex.data.settings.ExplorerViewMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.DevicesViewModel
import com.fileapex.presentation.ExplorerSplitSession
import com.fileapex.platform.FileApexBackHandler
import com.fileapex.ui.adaptive.SimpleDestination

/** Header state of an explorer belongs to that explorer, so it is dropped when the destination no longer shows one. */
@Composable
internal fun SimpleExplorerChromeResetEffect(explorerVisible: Boolean, state: SimpleHomeState) {
    LaunchedEffect(explorerVisible) {
        if (!explorerVisible) state.resetExplorerChrome()
    }
}

/** Split view opens the active device on its second pane once, and again only when the active device changes. */
@Composable
internal fun SimpleSplitAutoSelectEffect(
    destination: SimpleDestination,
    explorerViewMode: ExplorerViewMode,
    active: DeviceListRow?,
    secondaryTarget: BrowseTarget?,
    splitSession: ExplorerSplitSession,
    devicesViewModel: DevicesViewModel
) {
    var selectedFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(explorerViewMode, active?.deviceId, active?.online, destination) {
        val device = active
        if (explorerViewMode != ExplorerViewMode.Split || !SimpleSplitViewPolicy.isSplitSupported(destination)) {
            selectedFor = null
            return@LaunchedEffect
        }
        if (destination == SimpleDestination.Browse) {
            if (secondaryTarget != null && selectedFor != "local:${device?.deviceId}") {
                selectedFor = "local:${device?.deviceId}"
                splitSession.selectLocal()
            }
            return@LaunchedEffect
        }
        if (device != null && device.online && secondaryTarget == null && selectedFor != device.deviceId) {
            selectedFor = device.deviceId
            devicesViewModel.openDeviceOrExplain(device.deviceId) { splitSession.select(it) }
        }
    }
}

/** The Browse destination follows the active device: cleared while it is offline, reopened when it changes. */
@Composable
internal fun SimpleBrowseTargetEffect(
    destination: SimpleDestination,
    active: DeviceListRow?,
    state: SimpleHomeState,
    devicesViewModel: DevicesViewModel
) {
    LaunchedEffect(destination, active?.deviceId, active?.online) {
        if (destination != SimpleDestination.Browse) return@LaunchedEffect
        val device = active
        if (device == null || !device.online) {
            state.browseTarget = null
            return@LaunchedEffect
        }
        if (state.browseTarget?.deviceId != device.deviceId) {
            state.browseTarget = null
            devicesViewModel.openDeviceOrExplain(device.deviceId) { state.browseTarget = it }
        }
    }
}

/** A device removed while its details panel is open closes the panel. */
@Composable
internal fun SimpleInspectedDeviceGuardEffect(state: SimpleHomeState, rows: List<DeviceListRow>) {
    LaunchedEffect(state.inspectedDeviceId, rows) {
        val inspected = state.inspectedDeviceId
        if (inspected != null && rows.none { it.deviceId == inspected }) {
            state.inspectedDeviceId = null
        }
    }
}

/** Back closes the topmost layer first, then walks the destinations. */
@Composable
internal fun SimpleHomeBackHandler(
    state: SimpleHomeState,
    destination: SimpleDestination,
    onGoHome: () -> Unit
) {
    val enabled = state.showDevicesPopover ||
        state.popover != null ||
        state.rightPanelOpen ||
        state.leftDrawerOpen ||
        SimpleBackNavigationPolicy.shouldInterceptSystemBack(destination, state.browseTarget != null, false)
    FileApexBackHandler(enabled = enabled) {
        when {
            state.showDevicesPopover -> state.showDevicesPopover = false
            state.popover != null -> state.popover = null
            state.inspectedFile != null -> state.inspectedFile = null
            state.inspectedDeviceId != null -> state.inspectedDeviceId = null
            state.leftDrawerOpen -> state.leftDrawerOpen = false
            else -> onGoHome()
        }
    }
}
