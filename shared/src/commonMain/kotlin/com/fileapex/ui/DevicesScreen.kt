package com.fileapex.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.traits
import com.fileapex.di.FileApexServices
import com.fileapex.domain.demo.DemoModeState
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.OnboardingPermissionStep
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DevicesViewModel
import com.fileapex.ui.adaptive.CompactDevicesTitleBand
import com.fileapex.ui.adaptive.JadedRaisedTile
import com.fileapex.ui.adaptive.simple.PostPairBackgroundSetupBanner
import com.fileapex.ui.devices.DevicesActionBar
import com.fileapex.ui.devices.DevicesDialogs
import com.fileapex.ui.devices.PairedDevicesList
import com.fileapex.ui.devices.PendingDelete
import com.fileapex.ui.theme.FluxGlassPalette
import com.fileapex.ui.theme.isFileApexCleanModern
import com.fileapex.ui.theme.fileApexHeaderActionTint
import com.fileapex.ui.theme.fileApexTileTint
import com.fileapex.ui.theme.isFileApexCleanCurved
import kotlinx.coroutines.flow.distinctUntilChanged

enum class HomeTab {
    Devices,
    Files,
    Settings
}

enum class DevicesScreenLayoutMode {
    /** Phone / folded: full scaffold with bottom bar. */
    FullScreen,
    /** Tablet / unfolded list pane (~35%). */
    ListPane
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DevicesScreen(
    onOpenDevice: (BrowseTarget) -> Unit,
    onOpenLocalFiles: () -> Unit,
    onGenerateQr: () -> Unit,
    onJoinDevice: () -> Unit,
    onOpenSettings: () -> Unit,
    onExitApp: () -> Unit,
    onOpenNotes: () -> Unit = {},
    onOpenTransferQueue: () -> Unit = {},
    embeddedInCompactShell: Boolean = false,
    viewModel: DevicesViewModel = viewModel { DevicesViewModel() },
    layoutMode: DevicesScreenLayoutMode = DevicesScreenLayoutMode.FullScreen,
    selectedDeviceId: String? = null,
    onboardingSteps: List<OnboardingPermissionStep> = emptyList(),
    onOpenBackgroundSetup: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val isInitialLoadComplete by viewModel.isInitialLoadComplete.collectAsState()
    val deviceRows by viewModel.deviceRows.collectAsState()
    val viewMode by FileApexServices.settings.explorer.devicesViewMode.collectAsState()
    val friendRows = com.fileapex.ui.devices.rememberFriendDeviceRows()
    val friendActions = com.fileapex.ui.devices.rememberFriendDeviceActions { onOpenLocalFiles() }
    val listRows = if (state.deviceOrderEditMode) state.editOrderRows else com.fileapex.ui.devices.rowsWithFriendsLast(deviceRows, friendRows, isInitialLoadComplete)
    val editMode = state.deviceOrderEditMode
    val snackbarHostState = remember { SnackbarHostState() }
    var addMenuOpen by rememberKept("devices-add-menu") { mutableStateOf(false) }
    var pendingDelete by rememberKept("devices-pending-delete") { mutableStateOf<PendingDelete?>(null) }
    var renameText by rememberKept("devices-rename-text") { mutableStateOf("") }
    var pinText by rememberKept("devices-pin-text") { mutableStateOf("") }
    var confirmExit by rememberKept("devices-confirm-exit") { mutableStateOf(false) }
    val isListPane = layoutMode == DevicesScreenLayoutMode.ListPane

    val deviceOrderHeaderActions: @Composable RowScope.() -> Unit = {
        val currentTheme = LocalAppTheme.current
        val editTint = when {
            currentTheme.traits.fluxSurfaces -> FluxGlassPalette.headerIcon
            currentTheme.traits.reorderAccent -> FluxGlassPalette.accent
            else -> fileApexHeaderActionTint()
        }
        if (!currentTheme.traits.orbitalHome && (editMode || deviceRows.isNotEmpty())) {
            DevicesOrderActionButtons(
                editMode = editMode,
                editTint = editTint,
                isFluxOrCleanModern = currentTheme.traits.fluxSurfaces || isFileApexCleanModern(),
                onRevert = viewModel::revertDeviceOrderInEditMode,
                onSave = viewModel::saveDeviceOrderAndExitEditMode,
                onEnterEdit = viewModel::enterDeviceOrderEditMode
            )
        }
    }
    val listState = rememberDevicesListState(viewModel)
    val currentOnOpenDevice by rememberUpdatedState(onOpenDevice)

    DevicesSnackbars(state, snackbarHostState, LocalShowsTransferBanner.current, viewModel::dismissMessages)

    val currentTheme = LocalAppTheme.current
    val isGlassTheme = currentTheme.traits.glassChrome
    Scaffold(
        containerColor = if (isGlassTheme) Color.Transparent else MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        val isKineticSphere = currentTheme.traits.orbitalHome
        val isFreestyle = currentTheme.traits.canvasHome
        val isCarousel = currentTheme.traits.dockHome
        val openDevice: (String) -> Unit = { id -> if (!friendActions.open(id)) viewModel.openDeviceOrExplain(id) { currentOnOpenDevice(it) } }
        val renameDevice: (String, String) -> Unit = { deviceId, deviceName ->
            if (!friendActions.rename(deviceId, deviceName)) { renameText = deviceName; viewModel.beginRename(deviceId) }
        }
        val showDetails: (String) -> Unit = { deviceId ->
            if (!friendActions.details(deviceId)) viewModel.requestDeviceDetails(deviceId)
        }
        val sendClipboardTo: (String) -> Unit = { deviceId ->
            if (!friendActions.isFriend(deviceId)) viewModel.sendClipboardToDevice(deviceId)
        }
        val removeDevice: (String, String) -> Unit = { deviceId, deviceName ->
            if (!friendActions.remove(deviceId)) pendingDelete = PendingDelete(deviceId, deviceName)
        }
        val dropFiles: (String, List<String>) -> Unit = { deviceId, paths ->
            if (!friendActions.drop(deviceId, paths)) viewModel.sendDroppedLocalFiles(deviceId, paths)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (embeddedInCompactShell && !isListPane) {
                CompactDevicesTitleBand(
                    actions = deviceOrderHeaderActions,
                    showLayoutView = true,
                    onToggleLayoutView = {
                        if (isFreestyle) {
                            val current = FileApexServices.settings.freestyle.layoutModeFlow.value
                            FileApexServices.settings.freestyle.setLayoutMode(current.next())
                        } else {
                            FileApexServices.settings.explorer.setDevicesViewMode(viewMode.toggled())
                        }
                    },
                    showCloseService = true,
                    onCloseService = onExitApp,
                    onOpenNotes = onOpenNotes,
                    onOpenTransferQueue = onOpenTransferQueue
                )
            }
            val isDemoActive by DemoModeState.isDemoModeActive.collectAsState()
            DevicesScreenTopBanners(
                showDemoBanner = isDemoActive,
                onExitDemo = { DemoModeState.exitDemo() },
                pairedCount = if (isInitialLoadComplete) deviceRows.size else 0,
                onboardingSteps = onboardingSteps,
                onOpenBackgroundSetup = onOpenBackgroundSetup
            )
            UnpairedLanDiscoverySection(
                devicesViewModel = viewModel,
                pairedRowsCount = deviceRows.size,
                isInitialLoadComplete = isInitialLoadComplete,
                isDemoActive = isDemoActive,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            if (isFreestyle) {
                FreestyleDevicesView(
                    deviceRows = listRows,
                    connectingDeviceId = state.connectingDeviceId,
                    selectedDeviceId = selectedDeviceId,
                    isEditMode = editMode,
                    onOpenDevice = openDevice,
                    onRenameDevice = renameDevice,
                    onDeviceDetails = showDetails,
                    onSendClipboardDevice = sendClipboardTo,
                    onRemoveDevice = removeDevice,
                    onFilesDropped = dropFiles,
                    onSaveDeviceCardPosition = viewModel::saveDeviceCardPosition,
                    onSaveDeviceTilePosition = viewModel::saveDeviceTilePosition,
                    onSaveDeviceCardMenuOrder = viewModel::saveDeviceCardMenuOrder,
                    onSaveDeviceTileMenuOrder = viewModel::saveDeviceTileMenuOrder,
                    onGenerateQr = onGenerateQr,
                    onJoinDevice = onJoinDevice,
                    onCheckBatteries = { viewModel.checkBatteries() },
                    onSendClipboard = viewModel::sendClipboardNow,
                    onOpenLocalFiles = onOpenLocalFiles,
                    onOpenSettings = onOpenSettings,
                    thisDeviceTarget = viewModel.thisDeviceTarget(),
                    onResolveBrowseTarget = { deviceId, onTargetResolved ->
                        if (!friendActions.open(deviceId)) viewModel.openDeviceOrExplain(deviceId) { target ->
                            onTargetResolved(target)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else if (isCarousel) {
                com.fileapex.ui.carousel.CarouselDevicesView(
                    deviceRows = listRows,
                    details = state.deviceDetails,
                    onOpenDevice = openDevice,
                    onRenameDevice = renameDevice,
                    onDeviceDetails = showDetails,
                    onDismissDetails = viewModel::dismissDeviceDetails,
                    onSendClipboardDevice = sendClipboardTo,
                    onRemoveDevice = removeDevice,
                    onFilesDropped = dropFiles,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else if (isKineticSphere && !editMode) {
                KineticSphereDevicesView(
                    deviceRows = listRows,
                    onOpenDevice = openDevice,
                    onRenameDevice = renameDevice,
                    onDeviceDetails = showDetails,
                    onSendClipboardDevice = sendClipboardTo,
                    onRemoveDevice = removeDevice,
                    onFilesDropped = dropFiles,
                    onGenerateQr = onGenerateQr,
                    onJoinDevice = onJoinDevice,
                    onCheckBatteries = { viewModel.checkBatteries() },
                    onSendClipboard = viewModel::sendClipboardNow,
                    onOpenNotes = onOpenNotes,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
                PairedDevicesList(
                    listState = listState,
                    viewMode = viewMode,
                    layoutMode = layoutMode,
                    deviceRows = listRows,
                    isInitialLoadComplete = isInitialLoadComplete,
                    editMode = editMode,
                    connectingDeviceId = if (editMode) null else state.connectingDeviceId,
                    selectedDeviceId = selectedDeviceId,
                    onAddDevice = { addMenuOpen = true },
                    onOpenDevice = openDevice,
                    onRenameDevice = renameDevice,
                    onDeviceDetails = showDetails,
                    onSendClipboardDevice = sendClipboardTo,
                    onRemoveDevice = removeDevice,
                    onFilesDropped = dropFiles,
                    onReorder = viewModel::reorderEditDevice,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            // Always pinned above bottom navigation, not overlapping the list.
            if (!editMode && !isKineticSphere && !isFreestyle && !isCarousel) {
                DevicesActionBar(
                    state = state,
                    addMenuOpen = addMenuOpen,
                    onAddMenuOpenChange = { addMenuOpen = it },
                    onSendClipboard = viewModel::sendClipboardNow,
                    onGenerateQr = onGenerateQr,
                    onJoinDevice = onJoinDevice
                )
            }
        }
    }

    DevicesDialogs(
        state = state,
        viewModel = viewModel,
        renameText = renameText,
        onRenameTextChange = { renameText = it },
        pinText = pinText,
        onPinTextChange = { pinText = it },
        pendingDelete = pendingDelete,
        onPendingDeleteChange = { pendingDelete = it },
        confirmExit = confirmExit,
        onConfirmExitChange = { confirmExit = it },
        onExitApp = onExitApp
    )
}

/** The device list's scroll, kept in the view model so it outlives leaving the page. */
@Composable
private fun rememberDevicesListState(viewModel: DevicesViewModel): LazyListState {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = viewModel.initialListScrollIndex(),
        initialFirstVisibleItemScrollOffset = viewModel.initialListScrollOffset()
    )
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                viewModel.saveListScroll(index, offset)
            }
    }
    return listState
}

@Composable
private fun DevicesOrderActionButtons(
    editMode: Boolean,
    editTint: Color,
    isFluxOrCleanModern: Boolean,
    onRevert: () -> Unit,
    onSave: () -> Unit,
    onEnterEdit: () -> Unit
) {
    if (editMode) {
        TextButton(onClick = onRevert) { Text(stringRes("revert"), color = editTint) }
        val doneColor = if (isFluxOrCleanModern) MaterialTheme.colorScheme.primary else Color(0xFF00E676)
        TextButton(onClick = onSave) { Text(stringRes("done"), color = doneColor) }
    } else if (isFileApexCleanCurved()) {
        Box(modifier = Modifier.size(40.dp).clickable(onClick = onEnterEdit), contentAlignment = Alignment.Center) {
            JadedRaisedTile(tileSize = 28.dp) {
                Icon(Icons.Filled.Edit, stringRes("reorder_devices"), Modifier.size(16.dp), tint = fileApexTileTint())
            }
        }
    } else {
        IconButton(onClick = onEnterEdit) {
            Icon(Icons.Filled.Edit, stringRes("reorder_devices"), tint = editTint)
        }
    }
}

@Composable
internal fun DevicesScreenTopBanners(
    showDemoBanner: Boolean,
    onExitDemo: () -> Unit,
    showClipboardBanner: Boolean = true,
    bannerModifier: Modifier = Modifier,
    pairedCount: Int = 0,
    onboardingSteps: List<OnboardingPermissionStep> = emptyList(),
    onOpenBackgroundSetup: () -> Unit = {}
) {
    if (!showDemoBanner && pairedCount > 0) {
        PostPairBackgroundSetupBanner(
            pairedCount = pairedCount,
            onboardingSteps = onboardingSteps,
            onReviewSetup = onOpenBackgroundSetup,
            onDismiss = {},
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
    }
    if (showClipboardBanner) {
        ClipboardAccessibilityBanner(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    SecretStorageBanner(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    WindowsFirewallBanner(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    if (showDemoBanner) {
        DemoModeBanner(onExitDemo = onExitDemo, modifier = bannerModifier)
    }
}
