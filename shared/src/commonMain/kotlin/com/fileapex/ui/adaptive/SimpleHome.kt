package com.fileapex.ui.adaptive

import com.fileapex.data.settings.ExplorerViewMode
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.data.settings.DesktopNavPosition
import com.fileapex.di.FileApexServices
import com.fileapex.domain.device.PhoneLocator
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.OnboardingPermissionStep
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.DevicesViewModel
import com.fileapex.presentation.ExplorerSplitSession
import com.fileapex.ui.DevicesSnackbars
import com.fileapex.ui.FileApexScaffold
import com.fileapex.ui.SettingsDeepLink
import com.fileapex.ui.adaptive.simple.OtherThemesHintEffect
import com.fileapex.ui.adaptive.simple.SimpleDestinationContent
import com.fileapex.ui.adaptive.simple.SimpleDevicesPopover
import com.fileapex.ui.adaptive.simple.SimpleDrawerLayoutPolicy
import com.fileapex.ui.adaptive.simple.SimpleHomeAdaptiveLayout
import com.fileapex.ui.adaptive.simple.SimpleHomeBackHandler
import com.fileapex.ui.adaptive.simple.SimpleInspectedDeviceGuardEffect
import com.fileapex.ui.adaptive.simple.SimpleBrowseTargetEffect
import com.fileapex.ui.adaptive.simple.SimpleExplorerChromeResetEffect
import com.fileapex.ui.adaptive.simple.SimpleSplitAutoSelectEffect
import com.fileapex.ui.adaptive.simple.SimpleHomeState
import com.fileapex.ui.adaptive.simple.SimpleHomeDialogs
import com.fileapex.ui.adaptive.simple.SimpleHomePopoverLayer
import com.fileapex.ui.adaptive.simple.SimpleHomeSplitState
import com.fileapex.ui.adaptive.simple.SimpleInspectedFile
import com.fileapex.ui.adaptive.simple.SimpleNavPlacementPolicy
import com.fileapex.ui.adaptive.simple.SimpleTopBar
import com.fileapex.ui.adaptive.simple.SimpleTopBarPolicy
import kotlinx.coroutines.launch

enum class SimpleDestination { Home, LocalFiles, Browse, Info, Settings }

@Composable
fun SimpleHome(
    destination: SimpleDestination,
    onDestinationChange: (SimpleDestination) -> Unit,
    isWide: Boolean,
    devicesViewModel: DevicesViewModel,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    onGenerateQr: () -> Unit,
    onJoinDevice: () -> Unit,
    onExitApp: () -> Unit = {},
    onOpenTransferQueue: () -> Unit,
    onOpenNotes: () -> Unit,
    onboardingSteps: List<OnboardingPermissionStep> = emptyList(),
    settingsDeepLink: SettingsDeepLink?,
    onSettingsDeepLinkChange: (SettingsDeepLink?) -> Unit,
    settingsContent: @Composable (deepLink: SettingsDeepLink?, onDeepLinkConsumed: () -> Unit) -> Unit
) {
    val settings = FileApexServices.settings
    val devicesState by devicesViewModel.uiState.collectAsState()
    val rows by devicesViewModel.deviceRows.collectAsState()
    val hintShown by settings.onboarding.otherThemesHintShown.collectAsState()
    val active = rememberSimpleActiveDevice(rows)
    val home = remember { SimpleHomeState() }
    DisposableEffect(Unit) {
        onDispose { devicesViewModel.dismissDeviceDetails() }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val splitSession: ExplorerSplitSession = viewModel { ExplorerSplitSession() }
    val secondaryTarget by splitSession.secondaryTarget.collectAsState()
    val explorerViewMode by settings.explorer.viewMode.collectAsState()
    val homeSplitState = remember { SimpleHomeSplitState() }
    LaunchedEffect(explorerViewMode) { homeSplitState.onViewModeChanged(explorerViewMode) }
    DisposableEffect(Unit) {
        onDispose { homeSplitState.onNavigateAway(settings.explorer.viewMode.value, settings.explorer::setViewMode) }
    }
    SimpleSplitAutoSelectEffect(destination, explorerViewMode, active, secondaryTarget, splitSession, devicesViewModel)
    val scope = rememberCoroutineScope()
    val noDeviceMessage = stringRes("simple_no_device_title")
    val isDesktop = usesDesktopFileSelection()
    val useSidePanels = SimpleDrawerLayoutPolicy.useSidePanels(isWide = isWide, isDesktop = isDesktop)

    OtherThemesHintEffect(rows.size, hintShown) { home.showOtherThemesHint = true }
    DevicesSnackbars(devicesState, snackbarHostState, progressShownElsewhere = true, onShown = devicesViewModel::dismissMessages)
    val explorerVisible = destination == SimpleDestination.LocalFiles || destination == SimpleDestination.Browse
    SimpleExplorerChromeResetEffect(explorerVisible, home)
    SimpleBrowseTargetEffect(destination, active, home, devicesViewModel)

    val goTo: (SimpleDestination) -> Unit = { next ->
        when {
            next == SimpleDestination.LocalFiles && !hasStoragePermission -> onRequestStoragePermission()
            else -> {
                if (destination != SimpleDestination.Home && next != destination) {
                    homeSplitState.onNavigateAway(explorerViewMode, settings.explorer::setViewMode)
                }
                if (next == SimpleDestination.LocalFiles && settings.explorer.viewMode.value == ExplorerViewMode.Split) {
                    settings.explorer.setViewMode(ExplorerViewMode.List)
                }
                if (next != SimpleDestination.Settings) onSettingsDeepLinkChange(null)
                onDestinationChange(next)
            }
        }
    }
    val openSplitView: () -> Unit = {
        val splitDest = homeSplitState.launchFromHome(explorerViewMode, settings.explorer::setViewMode)
        goTo(splitDest)
    }
    val openRightDeviceDetails: (String) -> Unit = { deviceId -> home.inspectDevice(deviceId, useSidePanels) }
    val openRightFileInspector: (SimpleInspectedFile) -> Unit = { file -> home.inspectFile(file, useSidePanels) }
    val ringDevice: (DeviceListRow) -> Unit = { target ->
        if (!target.online) {
            scope.launch { snackbarHostState.showSnackbar(noDeviceMessage) }
        } else {
            scope.launch {
                val ok = PhoneLocator.start(target.deviceId, target.deviceName)
                snackbarHostState.showSnackbar(AppI18n.t(if (ok) "locate_phone_sent" else "locate_phone_failed", target.deviceName))
            }
        }
    }
    SimpleHomeBackHandler(home, destination) { goTo(SimpleDestination.Home) }

    val navPositionPref by settings.desktop.navPosition.collectAsState()
    val navPosition = SimpleNavPlacementPolicy.resolve(isDesktop = isDesktop, windowIsWide = isWide, desktopPosition = navPositionPref)
    val hideNavBar = SimpleDrawerLayoutPolicy.shouldHideNavBar(home.leftDrawerOpen, home.rightPanelOpen, useSidePanels)
    val bulletinTracker by FileApexServices.bulletinUnread.collectAsState()
    val bulletinUnread by remember(bulletinTracker) {
        bulletinTracker?.unread ?: kotlinx.coroutines.flow.MutableStateFlow(0)
    }.collectAsState()
    val inspectedDevice = remember(home.inspectedDeviceId, rows) { rows.firstOrNull { it.deviceId == home.inspectedDeviceId } }
    SimpleInspectedDeviceGuardEffect(home, rows)

    val content: @Composable () -> Unit = {
        SimpleDestinationContent(
            destination = destination,
            devicesViewModel = devicesViewModel,
            rows = rows,
            active = active,
            browseTarget = home.browseTarget,
            onBrowseTargetChange = { home.browseTarget = it },
            secondaryTarget = secondaryTarget,
            splitSession = splitSession,
            isConnecting = devicesState.connectingDeviceId != null,
            onboardingSteps = onboardingSteps,
            hasStoragePermission = hasStoragePermission,
            isWide = isWide,
            noDeviceMessage = noDeviceMessage,
            scope = scope,
            snackbarHostState = snackbarHostState,
            onRequestStoragePermission = onRequestStoragePermission,
            onAddDevice = onGenerateQr,
            onJoinDevice = onJoinDevice,
            onGoTo = goTo,
            onOpenSplitView = openSplitView,
            onOpenNotes = onOpenNotes,
            onOpenDeviceDetails = openRightDeviceDetails,
            onRingDevice = ringDevice,
            onOpenDevices = { home.showDevicesPopover = true },
            onMenuAnchor = { home.menuAnchor = it },
            onSettingsDeepLinkChange = onSettingsDeepLinkChange,
            onExplorerRefreshChanged = { refreshing, doRefresh ->
                home.explorerRefreshing = refreshing
                home.explorerRefresh = doRefresh
            },
            onExplorerCommandsChanged = { home.explorerCommands = it },
            onInspectFile = openRightFileInspector,
            settingsDeepLink = settingsDeepLink,
            settingsContent = settingsContent
        )
    }

    FileApexScaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onGloballyPositioned { home.overlayOrigin = it.positionInWindow() }
        ) {
            home.windowWidthDp = maxWidth.value
            Column(modifier = Modifier.fillMaxSize()) {
                SimpleTopBar(
                    leftDrawerOpen = home.leftDrawerOpen,
                    onToggleLeftDrawer = { home.toggleLeftDrawer(useSidePanels) },
                    onCloseLeftDrawer = { home.leftDrawerOpen = false },
                    bulletinUnreadCount = bulletinUnread.takeIf { SimpleTopBarPolicy.showBulletinButton(destination) },
                    onOpenNotes = onOpenNotes,
                    showAlertTicker = destination == SimpleDestination.Home,
                    onOpenTransferQueue = onOpenTransferQueue,
                    explorerCommands = if (explorerVisible) home.explorerCommands else null,
                    showViewModeToggle = destination == SimpleDestination.LocalFiles,
                    onRefreshExplorer = if (explorerVisible) home.explorerRefresh else null,
                    explorerRefreshing = home.explorerRefreshing
                )
                SimpleHomeAdaptiveLayout(
                    navPosition = navPosition,
                    useSidePanels = useSidePanels,
                    hideNavBar = hideNavBar,
                    leftDrawerOpen = home.leftDrawerOpen,
                    rightPanelOpen = home.rightPanelOpen,
                    destination = destination,
                    popover = home.popover,
                    bulletinUnreadCount = bulletinUnread,
                    rows = rows,
                    active = active,
                    inspectedDevice = inspectedDevice,
                    inspectedFile = home.inspectedFile,
                    devicesViewModel = devicesViewModel,
                    onSelect = { dest -> if (dest == SimpleDestination.Browse) openSplitView() else goTo(dest) },
                    onOpenSplitView = openSplitView,
                    onOpenNotes = onOpenNotes,
                    onOpenTransferQueue = onOpenTransferQueue,
                    onTogglePopover = { kind -> home.popover = if (home.popover == kind) null else kind },
                    onMenuAnchor = { home.menuAnchor = it },
                    onHiddenChanged = { home.hiddenEntries = it },
                    onDismissLeftDrawer = { home.leftDrawerOpen = false },
                    onCheckBatteries = devicesViewModel::checkBatteries,
                    onSelectDevice = { id -> settings.pairLink.setActiveDeviceId(id) },
                    onInspectDevice = openRightDeviceDetails,
                    onSendClipboardTo = devicesViewModel::sendClipboardToDevice,
                    onRingDevice = ringDevice,
                    onAddDevice = onGenerateQr, onJoinDevice = onJoinDevice,
                    onCloseRightPanel = home::closeRightPanel,
                    onDismissFileInspector = { home.inspectedFile = null },
                    onBrowseInspectedDevice = { device ->
                        home.inspectedDeviceId = null
                        settings.pairLink.setActiveDeviceId(device.deviceId)
                        openSplitView()
                    },
                    onRequestRename = { home.renameTarget = it },
                    onRequestRemove = { home.removeTarget = it },
                    onSendInspectedFileToActive = { file ->
                        val targetPeer = active
                        when {
                            targetPeer == null || !targetPeer.online -> scope.launch { snackbarHostState.showSnackbar(noDeviceMessage) }
                            !file.isRemote -> devicesViewModel.sendDroppedLocalFiles(targetPeer.deviceId, listOf(file.item.absolutePath))
                            else -> file.onSendToPeer()
                        }
                    },
                    onCopiedSha256 = { scope.launch { snackbarHostState.showSnackbar(AppI18n.t("copied_to_clipboard")) } },
                    content = content
                )
            }
            SimpleHomePopoverLayer(
                popover = home.popover,
                lastPopover = home.lastPopover,
                menuAnchor = home.menuAnchor,
                overlayOrigin = home.overlayOrigin,
                anchoredBelow = navPosition != DesktopNavPosition.Bottom,
                rows = rows,
                active = active,
                hiddenEntries = home.hiddenEntries,
                onChangePopover = { home.popover = it },
                onNavigate = goTo,
                onLocateActive = ringDevice,
                onSwitchDevice = { home.showDevicesPopover = true },
                onGenerateQr = onGenerateQr,
                onJoinDevice = onJoinDevice,
                onConfirmRemove = { home.removeTarget = active },
                onSendClipboard = devicesViewModel::sendClipboardNow,
                onOpenNotes = onOpenNotes
            )
            if (home.showDevicesPopover) {
                SimpleDevicesPopover(
                    rows = rows,
                    activeDeviceId = active?.deviceId,
                    onSelectDevice = { id -> settings.pairLink.setActiveDeviceId(id) },
                    onAddDevice = onGenerateQr, onJoinDevice = onJoinDevice,
                    onDismiss = { home.showDevicesPopover = false }
                )
            }
        }
    }

    SimpleHomeDialogs(
        devicesViewModel = devicesViewModel,
        rows = rows,
        active = active,
        showSwitchDialog = home.showSwitchDialog,
        onDismissSwitch = { home.showSwitchDialog = false },
        removeTarget = home.removeTarget,
        onDismissRemove = { home.removeTarget = null },
        onAfterRemove = { removedId ->
            if (home.inspectedDeviceId == removedId) home.inspectedDeviceId = null
            if (active?.deviceId == removedId) goTo(SimpleDestination.Home)
        },
        renameTarget = home.renameTarget,
        onDismissRename = { home.renameTarget = null },
        showOtherThemesHint = home.showOtherThemesHint,
        onDismissOtherThemesHint = { home.showOtherThemesHint = false }
    )
}
