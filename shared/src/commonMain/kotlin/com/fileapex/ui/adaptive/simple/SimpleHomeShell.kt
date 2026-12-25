package com.fileapex.ui.adaptive.simple

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.DesktopNavPosition
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.DevicesViewModel
import com.fileapex.ui.LiveTransferBanner
import com.fileapex.ui.LocalShowsTransferBanner
import com.fileapex.ui.adaptive.SimpleDestination
import com.fileapex.ui.adaptive.SimplePopover
import com.fileapex.ui.adaptive.SimpleRailEntry

@Composable
internal fun ColumnScope.SimpleHomeAdaptiveLayout(
    navPosition: DesktopNavPosition,
    useSidePanels: Boolean,
    hideNavBar: Boolean,
    leftDrawerOpen: Boolean,
    rightPanelOpen: Boolean,
    destination: SimpleDestination,
    popover: SimplePopover?,
    bulletinUnreadCount: Int,
    rows: List<DeviceListRow>,
    active: DeviceListRow?,
    inspectedDevice: DeviceListRow?,
    inspectedFile: SimpleInspectedFile?,
    devicesViewModel: DevicesViewModel,
    onSelect: (SimpleDestination) -> Unit,
    onOpenSplitView: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenTransferQueue: () -> Unit,
    onTogglePopover: (SimplePopover) -> Unit,
    onMenuAnchor: (Rect) -> Unit,
    onHiddenChanged: (Set<SimpleRailEntry>) -> Unit,
    onDismissLeftDrawer: () -> Unit,
    onCheckBatteries: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onInspectDevice: (String) -> Unit,
    onSendClipboardTo: (String) -> Unit,
    onRingDevice: (DeviceListRow) -> Unit,
    onAddDevice: () -> Unit,
    onJoinDevice: () -> Unit,
    onCloseRightPanel: () -> Unit,
    onDismissFileInspector: () -> Unit,
    onBrowseInspectedDevice: (DeviceListRow) -> Unit,
    onRequestRename: (DeviceListRow) -> Unit,
    onRequestRemove: (DeviceListRow) -> Unit,
    onSendInspectedFileToActive: (SimpleInspectedFile) -> Unit,
    onCopiedSha256: () -> Unit,
    content: @Composable () -> Unit
) {
    val rail: @Composable () -> Unit = {
        SimpleRail(
            destination = destination,
            popover = popover,
            onSelect = onSelect,
            onTogglePopover = onTogglePopover,
            onMenuAnchor = onMenuAnchor,
            onHiddenChanged = onHiddenChanged
        )
    }
    val drawerBody: @Composable (Modifier) -> Unit = { mod ->
        SimpleLeftDrawerContent(
            destination = destination,
            bulletinUnreadCount = bulletinUnreadCount,
            rows = rows,
            activeDeviceId = active?.deviceId,
            onSelectDestination = { dest ->
                if (!useSidePanels) onDismissLeftDrawer()
                onSelect(dest)
            },
            onOpenSplitView = {
                if (!useSidePanels) onDismissLeftDrawer()
                onOpenSplitView()
            },
            onOpenNotes = {
                if (!useSidePanels) onDismissLeftDrawer()
                onOpenNotes()
            },
            onCheckBatteries = {
                if (!useSidePanels) onDismissLeftDrawer()
                onCheckBatteries()
            },
            onSelectDevice = { id ->
                onSelectDevice(id)
                if (!useSidePanels) onDismissLeftDrawer()
            },
            onInspectDevice = { id ->
                onInspectDevice(id)
                if (!useSidePanels) onDismissLeftDrawer()
            },
            onSendClipboardTo = onSendClipboardTo,
            onRingDevice = onRingDevice,
            onAddDevice = {
                if (!useSidePanels) onDismissLeftDrawer()
                onAddDevice()
            },
            onJoinDevice = {
                if (!useSidePanels) onDismissLeftDrawer()
                onJoinDevice()
            },
            modifier = mod
        )
    }
    val rightPanelBody: @Composable (Modifier) -> Unit = { mod ->
        when {
            inspectedFile != null -> SimpleFileInspectorPanel(
                inspected = inspectedFile,
                activeDevice = active,
                onClose = onCloseRightPanel,
                onSendToActive = { onSendInspectedFileToActive(inspectedFile) },
                onSendToPeer = inspectedFile.onSendToPeer,
                onCopiedSha256 = onCopiedSha256,
                modifier = mod
            )
            inspectedDevice != null -> SimpleDeviceDetailsPanel(
                device = inspectedDevice,
                devicesViewModel = devicesViewModel,
                onClose = onCloseRightPanel,
                onBrowseFiles = onBrowseInspectedDevice,
                onSendClip = onSendClipboardTo,
                onRingDevice = onRingDevice,
                onRequestRename = onRequestRename,
                onRequestRemove = onRequestRemove,
                modifier = mod
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
        val centerClickDismissMod = if (useSidePanels && inspectedFile != null) {
            Modifier.pointerInput(inspectedFile) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) {
                            onDismissFileInspector()
                        }
                    }
                }
            }
        } else {
            Modifier
        }

        if (useSidePanels) {
            SimpleSidePanelsContent(
                navPosition = navPosition,
                hideNavBar = hideNavBar,
                leftDrawerOpen = leftDrawerOpen,
                rightPanelOpen = rightPanelOpen && (inspectedFile != null || inspectedDevice != null),
                destination = destination,
                centerClickDismissMod = centerClickDismissMod,
                drawerBody = drawerBody,
                rightPanelBody = rightPanelBody,
                rail = rail,
                onSelect = onSelect,
                onOpenTransferQueue = onOpenTransferQueue,
                content = content
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val contentFade = if (SimpleShellFadePolicy.fadeOuterContent(destination)) Modifier.fadeBottomEdge() else Modifier
                    Box(modifier = Modifier.fillMaxSize().then(contentFade)) {
                        CompositionLocalProvider(LocalShowsTransferBanner provides true) { content() }
                    }
                    Column(Modifier.align(Alignment.TopCenter)) {
                        com.fileapex.ui.TlsUnavailableBanner()
                        com.fileapex.ui.LocalNetworkBanner()
                    }
                    LiveTransferBanner(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        onOpenTransferQueue = onOpenTransferQueue
                    )
                }
                if (!hideNavBar && navPosition == DesktopNavPosition.Bottom) {
                    SimpleCompactBottom(
                        destination = destination,
                        onSelect = onSelect
                    )
                }
            }
        }

        if (!useSidePanels) {
            SimpleBottomSheetHost(
                visible = leftDrawerOpen,
                maxSheetHeight = maxHeight * 0.88f,
                onDismiss = onDismissLeftDrawer
            ) {
                drawerBody(Modifier.fillMaxWidth())
            }
            SimpleBottomSheetHost(
                visible = rightPanelOpen && (inspectedFile != null || inspectedDevice != null),
                maxSheetHeight = maxHeight * 0.88f,
                onDismiss = onCloseRightPanel
            ) {
                rightPanelBody(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BoxScope.SimpleBottomSheetHost(
    visible: Boolean,
    maxSheetHeight: androidx.compose.ui.unit.Dp,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    if (visible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = SimpleModernPalette.BackgroundDark,
            border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder),
            shadowElevation = 16.dp
        ) {
            content()
        }
    }
}

@Composable
private fun SimpleSidePanelsContent(
    navPosition: DesktopNavPosition,
    hideNavBar: Boolean,
    leftDrawerOpen: Boolean,
    rightPanelOpen: Boolean,
    destination: SimpleDestination,
    centerClickDismissMod: Modifier,
    drawerBody: @Composable (Modifier) -> Unit,
    rightPanelBody: @Composable (Modifier) -> Unit,
    rail: @Composable () -> Unit,
    onSelect: (SimpleDestination) -> Unit,
    onOpenTransferQueue: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (navPosition == DesktopNavPosition.Left && !hideNavBar) rail()
            AnimatedVisibility(
                visible = leftDrawerOpen,
                enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()
            ) {
                Row(modifier = Modifier.fillMaxHeight()) {
                    drawerBody(Modifier.width(236.dp))
                    VerticalDivider(color = SimpleModernPalette.ChromeBorder.copy(alpha = 0.45f))
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight().then(centerClickDismissMod)) {
                val contentFade = if (SimpleShellFadePolicy.fadeOuterContent(destination)) Modifier.fadeBottomEdge() else Modifier
                Box(modifier = Modifier.fillMaxSize().then(contentFade)) {
                    CompositionLocalProvider(LocalShowsTransferBanner provides true) { content() }
                }
                Column(Modifier.align(Alignment.TopCenter)) {
                    com.fileapex.ui.TlsUnavailableBanner()
                    com.fileapex.ui.LocalNetworkBanner()
                }
                LiveTransferBanner(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onOpenTransferQueue = onOpenTransferQueue
                )
            }
            AnimatedVisibility(
                visible = rightPanelOpen,
                enter = expandHorizontally(expandFrom = Alignment.End) + fadeIn(),
                exit = shrinkHorizontally(shrinkTowards = Alignment.End) + fadeOut()
            ) {
                Row(modifier = Modifier.fillMaxHeight()) {
                    VerticalDivider(color = SimpleModernPalette.ChromeBorder.copy(alpha = 0.45f))
                    rightPanelBody(Modifier.width(320.dp))
                }
            }
            if (navPosition == DesktopNavPosition.Right && !hideNavBar) rail()
        }
        if (navPosition == DesktopNavPosition.Bottom && !hideNavBar) {
            SimpleCompactBottom(
                destination = destination,
                onSelect = onSelect
            )
        }
    }
}
