package com.fileapex.ui.adaptive

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.data.settings.DesktopNavPosition
import com.fileapex.di.FileApexServices
import com.fileapex.domain.device.PhoneLocator
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.FileApexBackHandler
import com.fileapex.platform.OnboardingPermissionStep
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.DevicesViewModel
import com.fileapex.presentation.ExplorerSplitSession
import com.fileapex.presentation.ExplorerViewMode
import com.fileapex.ui.DevicesSnackbars
import com.fileapex.ui.ExplorerHeaderCommands
import com.fileapex.ui.SettingsDeepLink
import com.fileapex.ui.adaptive.simple.OtherThemesHintEffect
import com.fileapex.ui.adaptive.simple.SimpleBackNavigationPolicy
import com.fileapex.ui.adaptive.simple.SimpleDestinationContent
import com.fileapex.ui.adaptive.simple.SimpleDevicesPopover
import com.fileapex.ui.adaptive.simple.SimpleDrawerLayoutPolicy
import com.fileapex.ui.adaptive.simple.SimpleHomeAdaptiveLayout
import com.fileapex.ui.adaptive.simple.SimpleHomeDialogs
import com.fileapex.ui.adaptive.simple.SimpleHomePopoverLayer
import com.fileapex.ui.adaptive.simple.SimpleHomeSplitState
import com.fileapex.ui.adaptive.simple.SimpleInspectedFile
import com.fileapex.ui.adaptive.simple.SimpleNavPlacementPolicy
import com.fileapex.ui.adaptive.simple.SimpleSplitViewPolicy
import com.fileapex.ui.adaptive.simple.SimpleTopBar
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
    val state by devicesViewModel.uiState.collectAsState()
    val rows by devicesViewModel.deviceRows.collectAsState()
    val hintShown by settings.otherThemesHintShown.collectAsState()
    val active = rememberSimpleActiveDevice(rows)

    var showSwitchDialog by remember { mutableStateOf(false) }
    var showDevicesPopover by remember { mutableStateOf(false) }
    var leftDrawerOpen by remember { mutableStateOf(false) }
    var inspectedDeviceId by remember { mutableStateOf<String?>(null) }
    var inspectedFile by remember { mutableStateOf<SimpleInspectedFile?>(null) }
    var popover by remember { mutableStateOf<SimplePopover?>(null) }
    var hiddenEntries by remember { mutableStateOf(emptySet<SimpleRailEntry>()) }
    var lastPopover by remember { mutableStateOf(SimplePopover.DeviceManagement) }
    LaunchedEffect(popover) { popover?.let { lastPopover = it } }
    var menuAnchor by remember { mutableStateOf<Rect?>(null) }
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(Unit) {
        onDispose { devicesViewModel.dismissDeviceDetails() }
    }
    var removeTarget by remember { mutableStateOf<DeviceListRow?>(null) }
    var renameTarget by remember { mutableStateOf<DeviceListRow?>(null) }
    var showOtherThemesHint by remember { mutableStateOf(false) }
    var browseTarget by remember { mutableStateOf<BrowseTarget?>(null) }
    var explorerRefresh by remember { mutableStateOf<(() -> Unit)?>(null) }
    var explorerRefreshing by remember { mutableStateOf(false) }
    var explorerCommands by remember { mutableStateOf<ExplorerHeaderCommands?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val splitSession: ExplorerSplitSession = viewModel { ExplorerSplitSession() }
    val secondaryTarget by splitSession.secondaryTarget.collectAsState()
    val explorerViewMode by settings.explorerViewMode.collectAsState()
    val homeSplitState = remember { SimpleHomeSplitState() }
    LaunchedEffect(explorerViewMode) { homeSplitState.onViewModeChanged(explorerViewMode) }
    DisposableEffect(Unit) {
        onDispose { homeSplitState.onNavigateAway(settings.explorerViewMode.value, settings::setExplorerViewMode) }
    }
    var splitAutoSelectedFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(explorerViewMode, active?.deviceId, active?.online, destination) {
        val device = active
        if (explorerViewMode != ExplorerViewMode.Split || !SimpleSplitViewPolicy.isSplitSupported(destination)) {
            splitAutoSelectedFor = null
            return@LaunchedEffect
        }
        if (destination == SimpleDestination.Browse) {
            if (secondaryTarget != null && splitAutoSelectedFor != "local:${device?.deviceId}") {
                splitAutoSelectedFor = "local:${device?.deviceId}"
                splitSession.selectLocal()
            }
            return@LaunchedEffect
        }
        if (device != null && device.online && secondaryTarget == null && splitAutoSelectedFor != device.deviceId) {
            splitAutoSelectedFor = device.deviceId
            devicesViewModel.openDeviceOrExplain(device.deviceId) { splitSession.select(it) }
        }
    }
    val scope = rememberCoroutineScope()
    val noDeviceMessage = stringRes("simple_no_device_title")
    val isDesktop = usesDesktopFileSelection()
    val useSidePanels = SimpleDrawerLayoutPolicy.useSidePanels(isWide = isWide, isDesktop = isDesktop)
    var windowWidthDp by remember { mutableStateOf(960f) }

    OtherThemesHintEffect(rows.size, hintShown) { showOtherThemesHint = true }
    DevicesSnackbars(state, snackbarHostState, progressShownElsewhere = true, onShown = devicesViewModel::dismissMessages)
    val explorerVisible = destination == SimpleDestination.LocalFiles || destination == SimpleDestination.Browse
    LaunchedEffect(explorerVisible) {
        if (!explorerVisible) {
            explorerRefresh = null
            explorerRefreshing = false
            explorerCommands = null
            inspectedFile = null
        }
    }
    LaunchedEffect(destination, active?.deviceId, active?.online) {
        if (destination != SimpleDestination.Browse) return@LaunchedEffect
        val device = active
        if (device == null || !device.online) {
            browseTarget = null
            return@LaunchedEffect
        }
        if (browseTarget?.deviceId != device.deviceId) {
            browseTarget = null
            devicesViewModel.openDeviceOrExplain(device.deviceId) { browseTarget = it }
        }
    }

    val goTo: (SimpleDestination) -> Unit = { next ->
        when {
            next == SimpleDestination.LocalFiles && !hasStoragePermission -> onRequestStoragePermission()
            else -> {
                if (destination != SimpleDestination.Home && next != destination) {
                    homeSplitState.onNavigateAway(explorerViewMode, settings::setExplorerViewMode)
                }
                if (next == SimpleDestination.LocalFiles && settings.explorerViewMode.value == ExplorerViewMode.Split) {
                    settings.setExplorerViewMode(ExplorerViewMode.List)
                }
                if (next != SimpleDestination.Settings) onSettingsDeepLinkChange(null)
                onDestinationChange(next)
            }
        }
    }
    val openSplitView: () -> Unit = {
        val splitDest = homeSplitState.launchFromHome(explorerViewMode, settings::setExplorerViewMode)
        goTo(splitDest)
    }
    val openRightDeviceDetails: (String) -> Unit = { deviceId ->
        inspectedFile = null
        inspectedDeviceId = deviceId
        if (!useSidePanels || SimpleDrawerLayoutPolicy.shouldCloseOppositePanel(windowWidthDp)) {
            leftDrawerOpen = false
        }
    }
    val openRightFileInspector: (SimpleInspectedFile) -> Unit = { file ->
        inspectedDeviceId = null
        inspectedFile = file
        if (!useSidePanels || SimpleDrawerLayoutPolicy.shouldCloseOppositePanel(windowWidthDp)) {
            leftDrawerOpen = false
        }
    }
    val toggleLeftDrawer: () -> Unit = {
        val next = !leftDrawerOpen
        leftDrawerOpen = next
        if (next && (!useSidePanels || SimpleDrawerLayoutPolicy.shouldCloseOppositePanel(windowWidthDp))) {
            inspectedDeviceId = null
            inspectedFile = null
        }
    }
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

    val rightPanelOpen = inspectedDeviceId != null || inspectedFile != null
    val backEnabled = showDevicesPopover ||
        popover != null ||
        rightPanelOpen ||
        leftDrawerOpen ||
        SimpleBackNavigationPolicy.shouldInterceptSystemBack(destination, browseTarget != null, false)
    FileApexBackHandler(enabled = backEnabled) {
        when {
            showDevicesPopover -> showDevicesPopover = false
            popover != null -> popover = null
            inspectedFile != null -> inspectedFile = null
            inspectedDeviceId != null -> inspectedDeviceId = null
            leftDrawerOpen -> leftDrawerOpen = false
            else -> goTo(SimpleDestination.Home)
        }
    }

    val navPositionPref by settings.desktopNavPosition.collectAsState()
    val navPosition = SimpleNavPlacementPolicy.resolve(isDesktop = isDesktop, windowIsWide = isWide, desktopPosition = navPositionPref)
    val hideNavBar = SimpleDrawerLayoutPolicy.shouldHideNavBar(leftDrawerOpen, rightPanelOpen, useSidePanels)
    val bulletinTracker by FileApexServices.bulletinUnread.collectAsState()
    val bulletinUnread by remember(bulletinTracker) {
        bulletinTracker?.unread ?: kotlinx.coroutines.flow.MutableStateFlow(0)
    }.collectAsState()
    val inspectedDevice = remember(inspectedDeviceId, rows) { rows.firstOrNull { it.deviceId == inspectedDeviceId } }
    LaunchedEffect(inspectedDeviceId, rows) {
        if (inspectedDeviceId != null && rows.none { it.deviceId == inspectedDeviceId }) {
            inspectedDeviceId = null
        }
    }

    val content: @Composable () -> Unit = {
        SimpleDestinationContent(
            destination = destination,
            devicesViewModel = devicesViewModel,
            rows = rows,
            active = active,
            browseTarget = browseTarget,
            onBrowseTargetChange = { browseTarget = it },
            secondaryTarget = secondaryTarget,
            splitSession = splitSession,
            isConnecting = state.connectingDeviceId != null,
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
            onOpenDevices = { showDevicesPopover = true },
            onMenuAnchor = { menuAnchor = it },
            onSettingsDeepLinkChange = onSettingsDeepLinkChange,
            onExplorerRefreshChanged = { refreshing, doRefresh ->
                explorerRefreshing = refreshing
                explorerRefresh = doRefresh
            },
            onExplorerCommandsChanged = { explorerCommands = it },
            onInspectFile = openRightFileInspector,
            settingsDeepLink = settingsDeepLink,
            settingsContent = settingsContent
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onGloballyPositioned { overlayOrigin = it.positionInWindow() }
        ) {
            windowWidthDp = maxWidth.value
            Column(modifier = Modifier.fillMaxSize()) {
                SimpleTopBar(
                    leftDrawerOpen = leftDrawerOpen,
                    onToggleLeftDrawer = toggleLeftDrawer,
                    onCloseLeftDrawer = { leftDrawerOpen = false },
                    bulletinUnreadCount = bulletinUnread,
                    onOpenNotes = onOpenNotes,
                    showAlertTicker = destination == SimpleDestination.Home,
                    onOpenTransferQueue = onOpenTransferQueue,
                    explorerCommands = if (explorerVisible) explorerCommands else null,
                    showViewModeToggle = destination == SimpleDestination.LocalFiles,
                    onRefreshExplorer = if (explorerVisible) explorerRefresh else null,
                    explorerRefreshing = explorerRefreshing
                )
                SimpleHomeAdaptiveLayout(
                    navPosition = navPosition,
                    useSidePanels = useSidePanels,
                    hideNavBar = hideNavBar,
                    leftDrawerOpen = leftDrawerOpen,
                    rightPanelOpen = rightPanelOpen,
                    destination = destination,
                    popover = popover,
                    bulletinUnreadCount = bulletinUnread,
                    rows = rows,
                    active = active,
                    inspectedDevice = inspectedDevice,
                    inspectedFile = inspectedFile,
                    devicesViewModel = devicesViewModel,
                    onSelect = { dest -> if (dest == SimpleDestination.Browse) openSplitView() else goTo(dest) },
                    onOpenSplitView = openSplitView,
                    onOpenNotes = onOpenNotes,
                    onOpenTransferQueue = onOpenTransferQueue,
                    onTogglePopover = { kind -> popover = if (popover == kind) null else kind },
                    onMenuAnchor = { menuAnchor = it },
                    onHiddenChanged = { hiddenEntries = it },
                    onDismissLeftDrawer = { leftDrawerOpen = false },
                    onCheckBatteries = devicesViewModel::checkBatteries,
                    onSelectDevice = { id -> settings.setSimpleActiveDeviceId(id) },
                    onInspectDevice = openRightDeviceDetails,
                    onSendClipboardTo = devicesViewModel::sendClipboardToDevice,
                    onRingDevice = ringDevice,
                    onAddDevice = onGenerateQr, onJoinDevice = onJoinDevice,
                    onCloseRightPanel = {
                        inspectedDeviceId = null
                        inspectedFile = null
                    },
                    onDismissFileInspector = { inspectedFile = null },
                    onBrowseInspectedDevice = { device ->
                        inspectedDeviceId = null
                        settings.setSimpleActiveDeviceId(device.deviceId)
                        openSplitView()
                    },
                    onRequestRename = { renameTarget = it },
                    onRequestRemove = { removeTarget = it },
                    onSendInspectedFileToActive = { file ->
                        val targetPeer = active
                        when {
                            targetPeer == null || !targetPeer.online -> scope.launch { snackbarHostState.showSnackbar(noDeviceMessage) }
                            !file.isRemote -> devicesViewModel.sendDroppedLocalFiles(targetPeer.deviceId, listOf(file.item.absolutePath))
                            else -> file.onSendToPeer()
                        }
                    },
                    onCopiedSha256 = { scope.launch { snackbarHostState.showSnackbar(AppI18n.t("copied")) } },
                    content = content
                )
            }
            SimpleHomePopoverLayer(
                popover = popover,
                lastPopover = lastPopover,
                menuAnchor = menuAnchor,
                overlayOrigin = overlayOrigin,
                anchoredBelow = navPosition != DesktopNavPosition.Bottom,
                rows = rows,
                active = active,
                hiddenEntries = hiddenEntries,
                onChangePopover = { popover = it },
                onNavigate = goTo,
                onLocateActive = ringDevice,
                onSwitchDevice = { showDevicesPopover = true },
                onGenerateQr = onGenerateQr,
                onJoinDevice = onJoinDevice,
                onConfirmRemove = { removeTarget = active },
                onSendClipboard = devicesViewModel::sendClipboardNow,
                onOpenNotes = onOpenNotes
            )
            if (showDevicesPopover) {
                SimpleDevicesPopover(
                    rows = rows,
                    activeDeviceId = active?.deviceId,
                    onSelectDevice = { id -> settings.setSimpleActiveDeviceId(id) },
                    onAddDevice = onGenerateQr, onJoinDevice = onJoinDevice,
                    onDismiss = { showDevicesPopover = false }
                )
            }
        }
    }

    SimpleHomeDialogs(
        devicesViewModel = devicesViewModel,
        rows = rows,
        active = active,
        showSwitchDialog = showSwitchDialog,
        onDismissSwitch = { showSwitchDialog = false },
        removeTarget = removeTarget,
        onDismissRemove = { removeTarget = null },
        onAfterRemove = { removedId ->
            if (inspectedDeviceId == removedId) inspectedDeviceId = null
            if (active?.deviceId == removedId) goTo(SimpleDestination.Home)
        },
        renameTarget = renameTarget,
        onDismissRename = { renameTarget = null },
        showOtherThemesHint = showOtherThemesHint,
        onDismissOtherThemesHint = { showOtherThemesHint = false }
    )
}
