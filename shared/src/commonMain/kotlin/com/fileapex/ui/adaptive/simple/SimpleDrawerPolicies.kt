package com.fileapex.ui.adaptive.simple

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.ui.adaptive.SimpleDestination
import com.fileapex.ui.adaptive.SimplePopover

internal data class SimpleDrawerDeviceActions(
    val info: Boolean,
    val clipboard: Boolean,
    val ring: Boolean
)

internal data class SimpleInspectedFile(
    val item: RemoteFileItem,
    val isRemote: Boolean,
    val target: BrowseTarget,
    val photosAlbum: String? = null,
    val onSendToPeer: () -> Unit = {}
)

internal object SimpleDrawerLayoutPolicy {
    private const val BOTH_PANELS_MIN_WIDTH_DP = 1040f

    fun useSidePanels(isWide: Boolean, isDesktop: Boolean): Boolean = isWide || isDesktop

    fun shouldHideNavBar(
        leftDrawerOpen: Boolean,
        rightPanelOpen: Boolean,
        useSidePanels: Boolean
    ): Boolean = if (useSidePanels) leftDrawerOpen else (leftDrawerOpen || rightPanelOpen)

    fun shouldCloseOppositePanel(windowWidthDp: Float): Boolean =
        windowWidthDp < BOTH_PANELS_MIN_WIDTH_DP
}

internal object SimpleDrawerDeviceActionsPolicy {
    fun actionsFor(row: DeviceListRow): SimpleDrawerDeviceActions = when {
        row.isFriend -> SimpleDrawerDeviceActions(info = false, clipboard = false, ring = false)
        SimpleDeviceDetailsPolicy.isDocker(row) -> SimpleDrawerDeviceActions(info = true, clipboard = false, ring = false)
        PeerPlatform.isDesktop(row.os, row.platform) -> SimpleDrawerDeviceActions(info = true, clipboard = true, ring = false)
        else -> SimpleDrawerDeviceActions(info = true, clipboard = true, ring = true)
    }
}

internal object SimpleDeviceDetailsPolicy {
    fun isDocker(row: DeviceListRow): Boolean = row.isDocker

    fun typeLabelKey(row: DeviceListRow): String = when {
        isDocker(row) -> "device_type_docker"
        PeerPlatform.isDesktop(row.os, row.platform) -> "device_type_desktop"
        PeerPlatform.isAndroid(row.os, row.platform) -> "device_type_phone"
        else -> "device_type_device"
    }

    fun canSendClip(row: DeviceListRow): Boolean = !row.isFriend && !isDocker(row)

    fun canRing(row: DeviceListRow): Boolean =
        !row.isFriend && !isDocker(row) && PeerPlatform.isAndroid(row.os, row.platform)
}

internal object SimpleFileInspectorPolicy {
    fun showSha256(isRemote: Boolean, isDirectory: Boolean): Boolean = !isRemote && !isDirectory

    fun showShareLink(isRemote: Boolean, isDirectory: Boolean, guestLinkAvailable: Boolean): Boolean =
        !isRemote && !isDirectory && guestLinkAvailable

    fun primaryActionKey(item: RemoteFileItem): String = "send_to_device_named"
}

internal object SimpleNavDockToggleHelper {
    fun closeDrawerAndKeepBar(drawerOpen: Boolean): SimplePopover? = null
}

internal object SimpleTopBarPolicy {
    const val showLeftMenuButton: Boolean = false

    /** The file views need the room for their own buttons. */
    fun showBulletinButton(destination: SimpleDestination): Boolean =
        destination != SimpleDestination.LocalFiles && destination != SimpleDestination.Browse
}

internal object SimpleShellFadePolicy {
    fun fadeOuterContent(destination: SimpleDestination): Boolean = destination != SimpleDestination.Home
}

internal data class DropHighlightInsets(val start: Float, val top: Float, val end: Float, val bottom: Float)

internal object SimpleOverviewDropHighlightPolicy {
    fun insetsDp(): DropHighlightInsets = DropHighlightInsets(start = 6f, top = 4f, end = 8f, bottom = 10f)
}
