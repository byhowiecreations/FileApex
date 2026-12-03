package com.fileapex.ui.adaptive.simple

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.ui.ExplorerHeaderCommands
import com.fileapex.ui.adaptive.SimplePopover
import com.fileapex.ui.adaptive.SimpleRailEntry

/** What the Simple home screen is showing right now: drawers, panels, popovers, dialogs and the explorer header. */
internal class SimpleHomeState {
    var showSwitchDialog by mutableStateOf(false)
    var showDevicesPopover by mutableStateOf(false)
    var leftDrawerOpen by mutableStateOf(false)
    var inspectedDeviceId by mutableStateOf<String?>(null)
    var inspectedFile by mutableStateOf<SimpleInspectedFile?>(null)
    var hiddenEntries by mutableStateOf(emptySet<SimpleRailEntry>())
    var menuAnchor by mutableStateOf<Rect?>(null)
    var overlayOrigin by mutableStateOf(Offset.Zero)
    var removeTarget by mutableStateOf<DeviceListRow?>(null)
    var renameTarget by mutableStateOf<DeviceListRow?>(null)
    var showOtherThemesHint by mutableStateOf(false)
    var browseTarget by mutableStateOf<BrowseTarget?>(null)
    var explorerRefresh by mutableStateOf<(() -> Unit)?>(null)
    var explorerRefreshing by mutableStateOf(false)
    var explorerCommands by mutableStateOf<ExplorerHeaderCommands?>(null)
    var windowWidthDp by mutableStateOf(960f)

    private var currentPopover by mutableStateOf<SimplePopover?>(null)

    /** Kept after the popover closes so its exit animation still has content to draw. */
    var lastPopover by mutableStateOf(SimplePopover.DeviceManagement)
        private set

    var popover: SimplePopover?
        get() = currentPopover
        set(value) {
            currentPopover = value
            if (value != null) lastPopover = value
        }

    val rightPanelOpen: Boolean get() = inspectedDeviceId != null || inspectedFile != null

    fun inspectDevice(deviceId: String, useSidePanels: Boolean) {
        inspectedFile = null
        inspectedDeviceId = deviceId
        closeLeftDrawerIfOpposing(useSidePanels)
    }

    fun inspectFile(file: SimpleInspectedFile, useSidePanels: Boolean) {
        inspectedDeviceId = null
        inspectedFile = file
        closeLeftDrawerIfOpposing(useSidePanels)
    }

    fun toggleLeftDrawer(useSidePanels: Boolean) {
        val next = !leftDrawerOpen
        leftDrawerOpen = next
        if (next && (!useSidePanels || SimpleDrawerLayoutPolicy.shouldCloseOppositePanel(windowWidthDp))) {
            closeRightPanel()
        }
    }

    fun closeRightPanel() {
        inspectedDeviceId = null
        inspectedFile = null
    }

    fun resetExplorerChrome() {
        explorerRefresh = null
        explorerRefreshing = false
        explorerCommands = null
        inspectedFile = null
    }

    private fun closeLeftDrawerIfOpposing(useSidePanels: Boolean) {
        if (!useSidePanels || SimpleDrawerLayoutPolicy.shouldCloseOppositePanel(windowWidthDp)) {
            leftDrawerOpen = false
        }
    }
}
