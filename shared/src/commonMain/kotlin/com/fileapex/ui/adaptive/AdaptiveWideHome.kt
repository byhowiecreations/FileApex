package com.fileapex.ui.adaptive

import com.fileapex.data.settings.ExplorerViewMode
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.ui.EmptyState
import com.fileapex.ui.carousel.carouselPanel
import com.fileapex.ui.explorerIcon
import com.fileapex.ui.ExplorerIcon
import com.fileapex.i18n.stringRes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import com.fileapex.ui.FileApexIcons
import com.fileapex.data.settings.FreestyleLayoutMode
import com.fileapex.data.settings.KineticStyle
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.LocalKineticStyle
import com.fileapex.data.settings.traits
import com.fileapex.di.FileApexServices
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import com.fileapex.ui.theme.LocalJadedHazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DevicesViewModel
import com.fileapex.presentation.ExplorerSplitSession
import com.fileapex.ui.DevicesScreen
import com.fileapex.ui.DevicesScreenLayoutMode
import com.fileapex.ui.ExplorerHeaderCommands
import com.fileapex.ui.NoteHeaderButton
import com.fileapex.ui.NoteIconKind
import com.fileapex.ui.ExplorerViewModeToggle
import com.fileapex.ui.LiveTransferBanner
import com.fileapex.ui.LocalShowsTransferBanner
import com.fileapex.ui.QueuedFilesButton
import com.fileapex.ui.FileExplorerScreen
import com.fileapex.ui.HomeTab
import com.fileapex.platform.FileApexBackHandler
import com.fileapex.ui.SettingsDeepLink
import com.fileapex.ui.SettingsScreen
import com.fileapex.ui.SettingsScreenLayoutMode
import com.fileapex.platform.BackgroundPersistenceUiState
import com.fileapex.platform.OnboardingPermissionStep
import com.fileapex.ui.theme.fileApexChromeBottomEdge
import com.fileapex.ui.theme.fileApexChromeContainerColor
import com.fileapex.ui.theme.fileApexFloatingChrome
import com.fileapex.ui.theme.isFileApexCleanCurved
import com.fileapex.ui.theme.fileApexChromeContentColor
import com.fileapex.ui.theme.fileApexHeaderActionTint
import com.fileapex.ui.theme.isFileApexCleanModern

import com.fileapex.data.settings.DesktopNavPositionPolicy
import com.fileapex.platform.isDesktopHost
import com.fileapex.ui.DesktopHoverTooltip
import com.fileapex.ui.NavDockPositionToggle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Medium / Expanded home: teal navigation rail + list-detail (devices | explorer).
 */
@Composable
fun AdaptiveWideHome(
    selectedTab: HomeTab,
    onSelectTab: (HomeTab) -> Unit,
    selectedTarget: BrowseTarget?,
    selectedDeviceId: String?,
    onSelectDevice: (BrowseTarget) -> Unit,
    onOpenLocalFiles: () -> Unit,
    onGenerateQr: () -> Unit,
    onJoinDevice: () -> Unit,
    onExitApp: () -> Unit,
    onClearDetail: () -> Unit,
    appVersionName: String,
    devicesViewModel: DevicesViewModel,
    splitSession: ExplorerSplitSession,
    devicesViewMode: ExplorerViewMode = ExplorerViewMode.List,
    onToggleDevicesViewMode: () -> Unit = {},
    explorerViewMode: ExplorerViewMode = ExplorerViewMode.List,
    onToggleExplorerViewMode: () -> Unit = {},
    backgroundPersistence: BackgroundPersistenceUiState = BackgroundPersistenceUiState(),
    onRequestBatteryUnrestricted: () -> Unit = {},
    onOpenBackgroundPersistenceSettings: () -> Unit = {},
    onOpenUnusedAppRestrictionsSettings: () -> Unit = {},
    onOpenAppBatteryUsageSettings: () -> Unit = {},
    exactAlarmWarningActive: Boolean = false,
    onOpenExactAlarmSettings: () -> Unit = {},
    onOpenAppDetailsSettings: () -> Unit = {},
    onBeforeAllowOverCellularEnabled: (onProceed: () -> Unit) -> Unit = { it() },
    onOpenTransferQueue: () -> Unit = {},
    onOpenNotes: (() -> Unit)? = null,
    onboardingSteps: List<OnboardingPermissionStep> = emptyList(),
    deniedOnboardingStepIds: Set<String> = emptySet(),
    onGrantOnboardingStep: (String) -> Unit = {},
    settingsDeepLink: SettingsDeepLink? = null,
    onSettingsDeepLinkConsumed: () -> Unit = {},
    onOpenBackgroundSetup: () -> Unit = {}
) {
    val state by devicesViewModel.uiState.collectAsState()
    val deviceRows by devicesViewModel.deviceRows.collectAsState()
    val editMode = state.deviceOrderEditMode

    var explorerRefreshCallback by remember { mutableStateOf<(() -> Unit)?>(null) }
    var explorerIsRefreshing by remember { mutableStateOf(false) }
    var explorerHeaderCommands by remember { mutableStateOf<ExplorerHeaderCommands?>(null) }
    val secondaryTarget by splitSession.secondaryTarget.collectAsState()
    val readyDevices = deviceRows.filter { it.online }
    val explorerChromeVisible = selectedTab == HomeTab.Files ||
        (selectedTab == HomeTab.Devices && selectedTarget != null)
    LaunchedEffect(explorerChromeVisible) {
        if (!explorerChromeVisible) {
            explorerRefreshCallback = null
            explorerIsRefreshing = false
            explorerHeaderCommands = null
        }
    }
    val onRegisterRefresh: (Boolean, () -> Unit) -> Unit = { isRefreshing, doRefresh ->
        explorerIsRefreshing = isRefreshing
        explorerRefreshCallback = doRefresh
    }
    val onRegisterHeaderCommands: (ExplorerHeaderCommands?) -> Unit = { commands ->
        explorerHeaderCommands = commands
    }

    val deviceOrderHeaderActions: @Composable RowScope.() -> Unit = {
        if (!LocalAppTheme.current.traits.dockHome) DeviceOrderHeaderActions(devicesViewModel, editMode, deviceRows)
    }

    CompositionLocalProvider(LocalShowsTransferBanner provides true) {
    Column(modifier = Modifier.fillMaxSize()) {
        WideTopBar(
            onExitClick = onExitApp,
            selectedTab = selectedTab,
            hasActiveDetail = selectedTarget != null,
            devicesViewMode = devicesViewMode,
            onToggleDevicesViewMode = onToggleDevicesViewMode,
            explorerViewMode = explorerViewMode,
            onToggleExplorerViewMode = onToggleExplorerViewMode,
            onOpenTransferQueue = onOpenTransferQueue,
            onOpenNotes = onOpenNotes,
            onRefreshExplorer = if (explorerChromeVisible) explorerRefreshCallback else null,
            isExplorerRefreshing = explorerIsRefreshing,
            explorerHeaderCommands = if (explorerChromeVisible) explorerHeaderCommands else null,
            deviceOrderHeaderActions = deviceOrderHeaderActions
        )
        val currentTheme = LocalAppTheme.current
        val noRail = currentTheme.traits.let { it.canvasHome || it.dockHome }
        val navPositionPref by FileApexServices.settings.desktop.navPosition.collectAsState()
        val navPosition = DesktopNavPositionPolicy.resolve(currentTheme, isDesktop = isDesktopHost(), windowIsWide = true, desktopPosition = navPositionPref)
        ThemeNavContainer(
            navPosition = navPosition,
            selected = selectedTab,
            onDevices = { onSelectTab(HomeTab.Devices); if (selectedTarget != null) onClearDetail() },
            onFiles = { onSelectTab(HomeTab.Files); onOpenLocalFiles() },
            onSettings = { onSelectTab(HomeTab.Settings) },
            showNav = !noRail,
            modifier = Modifier.weight(1f)
        ) {
            // Registered before SettingsScreen's own handler, so sub-pages still step back first.
            FileApexBackHandler(enabled = selectedTab == HomeTab.Settings) { onSelectTab(HomeTab.Devices) }
            val isSpatialTheme = LocalAppTheme.current.traits.spatialHome
            when (selectedTab) {
                HomeTab.Settings -> {
                    val jadedSettings = LocalAppTheme.current.traits.orbitalHome &&
                        LocalKineticStyle.current == KineticStyle.JADED_STEEL
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight().carouselPanel(),
                        color = if (jadedSettings || LocalAppTheme.current.traits.dockHome) Color.Transparent else MaterialTheme.colorScheme.surface
                    ) {
                        SettingsScreen(
                            appVersionName = appVersionName,
                            onBack = { onSelectTab(HomeTab.Devices) },
                            // Rail is top-level nav; on Freestyle without rail, show back button.
                            showRootBackNavigation = noRail,
                            layoutMode = SettingsScreenLayoutMode.ListPane,
                            backgroundPersistence = backgroundPersistence,
                            onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
                            onOpenBackgroundPersistenceSettings = onOpenBackgroundPersistenceSettings,
                            onOpenUnusedAppRestrictionsSettings = onOpenUnusedAppRestrictionsSettings,
                            onOpenAppBatteryUsageSettings = onOpenAppBatteryUsageSettings,
                            exactAlarmWarningActive = exactAlarmWarningActive,
                            onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                            onOpenAppDetailsSettings = onOpenAppDetailsSettings,
                            onBeforeAllowOverCellularEnabled = onBeforeAllowOverCellularEnabled,
                            onboardingSteps = onboardingSteps,
                            deniedOnboardingStepIds = deniedOnboardingStepIds,
                            onGrantOnboardingStep = onGrantOnboardingStep,
                            onExitApp = onExitApp,
                            deepLink = settingsDeepLink,
                            onDeepLinkConsumed = onSettingsDeepLinkConsumed
                        )
                    }
                }
                HomeTab.Devices -> {
                    if (isSpatialTheme && selectedTarget == null) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            color = if (isSpatialTheme) Color.Transparent else MaterialTheme.colorScheme.surface
                        ) {
                            DevicesScreen(
                                onOpenDevice = onSelectDevice,
                                onOpenLocalFiles = onOpenLocalFiles,
                                onGenerateQr = onGenerateQr,
                                onJoinDevice = onJoinDevice,
                                onOpenSettings = { onSelectTab(HomeTab.Settings) },
                                onExitApp = onExitApp,
                                onOpenNotes = { onOpenNotes?.invoke() },
                                onOpenTransferQueue = onOpenTransferQueue,
                                viewModel = devicesViewModel,
                                layoutMode = DevicesScreenLayoutMode.FullScreen,
                                selectedDeviceId = selectedDeviceId,
                                onboardingSteps = onboardingSteps,
                                onOpenBackgroundSetup = onOpenBackgroundSetup
                            )
                        }
                    } else if (selectedTarget != null && isSpatialTheme) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight().carouselPanel(),
                            color = if (isSpatialTheme) Color.Transparent else MaterialTheme.colorScheme.surface
                        ) {
                            FileExplorerScreen(
                                target = selectedTarget,
                                onBack = onClearDetail,
                                layoutExpanded = true,
                                onRegisterRefresh = onRegisterRefresh,
                                onRegisterHeaderCommands = onRegisterHeaderCommands
                            )
                        }
                    } else {
                        DevicesSplitPane(
                            onSelectDevice = onSelectDevice,
                            onOpenLocalFiles = onOpenLocalFiles,
                            onGenerateQr = onGenerateQr,
                            onJoinDevice = onJoinDevice,
                            onSelectTab = onSelectTab,
                            onExitApp = onExitApp,
                            onOpenNotes = onOpenNotes,
                            onOpenTransferQueue = onOpenTransferQueue,
                            devicesViewModel = devicesViewModel,
                            selectedDeviceId = selectedDeviceId,
                            selectedTarget = selectedTarget,
                            onClearDetail = onClearDetail,
                            onRegisterRefresh = onRegisterRefresh,
                            onRegisterHeaderCommands = onRegisterHeaderCommands,
                            onboardingSteps = onboardingSteps,
                            onOpenBackgroundSetup = onOpenBackgroundSetup
                        )
                    }
                }
                HomeTab.Files -> {
                    WideFilesPane(
                        selectedTarget = selectedTarget,
                        devicesViewModel = devicesViewModel,
                        onClearDetail = onClearDetail,
                        onSelectTab = onSelectTab,
                        onRegisterRefresh = onRegisterRefresh,
                        onRegisterHeaderCommands = onRegisterHeaderCommands,
                        secondaryTarget = secondaryTarget,
                        readyDevices = readyDevices,
                        splitSession = splitSession
                    )
                }
            }
        }
        LiveTransferBanner(onOpenTransferQueue = onOpenTransferQueue)
    }
    }
}

@Composable
private fun WideTopBar(
    onExitClick: () -> Unit,
    selectedTab: HomeTab,
    hasActiveDetail: Boolean,
    devicesViewMode: ExplorerViewMode,
    onToggleDevicesViewMode: () -> Unit,
    explorerViewMode: ExplorerViewMode,
    onToggleExplorerViewMode: () -> Unit,
    onOpenTransferQueue: () -> Unit = {},
    onOpenNotes: (() -> Unit)? = null,
    onRefreshExplorer: (() -> Unit)? = null,
    isExplorerRefreshing: Boolean = false,
    explorerHeaderCommands: ExplorerHeaderCommands? = null,
    deviceOrderHeaderActions: @Composable RowScope.() -> Unit = {}
) {
    val isKineticSphere = LocalAppTheme.current.traits.orbitalHome
    val jadedHeader = isKineticSphere && LocalKineticStyle.current == KineticStyle.JADED_STEEL
    val showDevicesViewToggle = selectedTab == HomeTab.Devices && !hasActiveDetail && !isKineticSphere && !LocalAppTheme.current.traits.dockHome
    val showExplorerViewToggle = selectedTab == HomeTab.Files ||
        (selectedTab == HomeTab.Devices && hasActiveDetail)
    val headerShape = RoundedCornerShape(20.dp)
    val headerHaze = LocalJadedHazeState.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (jadedHeader) {
                    Modifier
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .clip(headerShape)
                        .then(
                            if (headerHaze != null) {
                                Modifier.hazeEffect(
                                    state = headerHaze,
                                    style = HazeStyle(
                                        backgroundColor = Color.Transparent,
                                        tints = listOf(HazeTint(Color.White.copy(alpha = 0.16f))),
                                        blurRadius = 24.dp,
                                        noiseFactor = 0.04f
                                    )
                                )
                            } else {
                                Modifier
                            }
                        )
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.22f),
                                1f to Color.White.copy(alpha = 0.10f)
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.18f), headerShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                } else {
                    Modifier
                        .fileApexChromeBottomEdge()
                        .then(
                            if (isFileApexCleanCurved()) {
                                Modifier.fileApexFloatingChrome(fileApexChromeContainerColor(), outer = PaddingValues(horizontal = 10.dp, vertical = 8.dp))
                            } else {
                                Modifier.background(fileApexChromeContainerColor())
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = if (isFileApexCleanModern()) 8.dp else 6.dp)
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val currentTheme = LocalAppTheme.current
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            if (isFileApexCleanModern() || currentTheme.traits.fluxSurfaces) {
                WideTopBarBrandMark()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = "FileApex",
                style = if (jadedHeader) {
                    MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 28.sp
                    )
                } else {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                },
                color = fileApexChromeContentColor()
            )
            if (!jadedHeader && currentTheme !in HEADER_WITHOUT_PAIRED_TITLE && selectedTab == HomeTab.Devices && !hasActiveDetail) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringRes("paired_devices_title"),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = fileApexChromeContentColor().copy(alpha = 0.85f),
                    softWrap = true, maxLines = 2
                )
            }
            if (onOpenNotes != null) HeaderAlertTicker(onOpenNotes, Modifier.weight(1f, fill = false))
        }
        TransferStatsPill(onOpenTransferQueue)
        val headerIconTint = fileApexHeaderActionTint(onChromeBar = true)
        QueuedFilesButton(
            onClick = onOpenTransferQueue,
            iconTint = headerIconTint
        )
        val isDevicesTab = selectedTab == HomeTab.Devices && !hasActiveDetail
        if (onOpenNotes != null && isDevicesTab && !currentTheme.traits.dockHome) {
            val noteIconKind = when {
                isFileApexCleanModern() -> NoteIconKind.BLACK
                currentTheme.traits.fluxSurfaces -> NoteIconKind.WHITE
                currentTheme.traits.glassChrome -> NoteIconKind.GREEN
                else -> NoteIconKind.WHITE
            }
            NoteHeaderButton(onOpenNotes = onOpenNotes, viewMode = devicesViewMode, iconKind = noteIconKind, modifier = Modifier.size(40.dp))
        }
        if (isDevicesTab) {
            if (showDevicesViewToggle) {
                val isFreestyle = currentTheme.traits.canvasHome
                if (isFreestyle) {
                    val freestyleMode by FileApexServices.settings.freestyle.layoutModeFlow.collectAsState()
                    val icon = when (freestyleMode) {
                        FreestyleLayoutMode.CARDS_VERTICAL -> explorerIcon(ExplorerIcon.CardsVertical)
                        FreestyleLayoutMode.CARDS_HORIZONTAL -> explorerIcon(ExplorerIcon.CardsHorizontal)
                        FreestyleLayoutMode.TILES -> FileApexIcons.Atr
                    }
                    val desc = when (freestyleMode) {
                        FreestyleLayoutMode.CARDS_VERTICAL -> "Vertical Cards Layout"
                        FreestyleLayoutMode.CARDS_HORIZONTAL -> "Horizontal Cards Layout"
                        FreestyleLayoutMode.TILES -> "Tiles Layout"
                    }
                    DesktopHoverTooltip(text = desc) { IconButton(
                        onClick = {
                            val current = FileApexServices.settings.freestyle.layoutModeFlow.value
                            FileApexServices.settings.freestyle.setLayoutMode(current.next())
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = desc,
                            tint = headerIconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    } }
                } else {
                    ExplorerViewModeToggle(
                        viewMode = devicesViewMode,
                        onToggle = onToggleDevicesViewMode,
                        iconTint = headerIconTint,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            if (DesktopNavPositionPolicy.showHeaderToggle(currentTheme, isDesktopHost())) {
                NavDockPositionToggle(modifier = Modifier.size(40.dp), iconTint = headerIconTint)
            }
            if (showDevicesViewToggle) {
                deviceOrderHeaderActions()
            }
        } else if (showExplorerViewToggle) {
            explorerHeaderCommands?.let { commands ->
                ExplorerHeaderCommandButtons(commands, jadedHeader)
            }
            ExplorerViewModeToggle(
                viewMode = explorerViewMode,
                onToggle = onToggleExplorerViewMode,
                includeSplit = true,
                iconTint = headerIconTint,
                modifier = Modifier.size(40.dp)
            )
            if (DesktopNavPositionPolicy.showHeaderToggle(currentTheme, isDesktopHost())) {
                NavDockPositionToggle(modifier = Modifier.size(40.dp), iconTint = headerIconTint)
            }
            if (onRefreshExplorer != null) {
                RefreshExplorerButton(onRefreshExplorer, isExplorerRefreshing, headerIconTint)
            }
        } else if (DesktopNavPositionPolicy.showHeaderToggle(currentTheme, isDesktopHost())) {
            NavDockPositionToggle(modifier = Modifier.size(40.dp), iconTint = headerIconTint)
        }
    }
}

@Composable
internal fun DetailEmptyState(onOpenLocalFiles: () -> Unit = {}) {
    EmptyState(
        icon = Icons.Filled.FolderOpen,
        title = stringRes("select_device_files"),
        hint = stringRes(if (usesDesktopFileSelection()) "select_device_files_dnd_hint" else "select_device_files_hint"),
        actionLabel = stringRes("open_local_files"),
        onAction = onOpenLocalFiles,
        modifier = Modifier.fillMaxSize()
    )
}
