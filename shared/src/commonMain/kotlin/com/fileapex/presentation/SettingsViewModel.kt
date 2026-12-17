package com.fileapex.presentation

import com.fileapex.presentation.settings.SettingsClipboardActions
import com.fileapex.presentation.settings.SettingsDeviceNameActions
import com.fileapex.presentation.settings.SettingsDriveActions
import com.fileapex.presentation.settings.SettingsGoogleActions
import com.fileapex.presentation.settings.SettingsStateMirror
import com.fileapex.presentation.settings.SettingsUpdateActions
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fileapex.cloud.GoogleLinkCoordinator
import com.fileapex.cloud.diagnostics.DiagnosticsCloudRelay
import com.fileapex.data.identity.LocalDeviceNameStore
import com.fileapex.data.identity.PeerDeviceNameLabel
import com.fileapex.data.identity.DeviceNamePeerLabelsStore
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.settings.PinIdleTimeout
import com.fileapex.data.settings.DesktopLayoutMode
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.data.settings.UpdateCheckUnit
import com.fileapex.data.settings.KineticStyle
import com.fileapex.data.settings.ThemeIconStyle
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.domain.clipboard.ClipboardShareMode
import com.fileapex.domain.diagnostics.DeviceDetailsDisplayPreferences
import com.fileapex.domain.diagnostics.DeviceDetailsFieldId
import com.fileapex.platform.BootLaunchPreference
import com.fileapex.platform.ServiceWatchdog
import com.fileapex.update.AppUpdateCoordinator
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.BulletinBoardStyle
import com.fileapex.data.settings.BulletinRemoteFilePurgePreference
import com.fileapex.data.settings.DriveRelayMaxMb

data class SettingsUiState(
    val googleAccountLinkEnabled: Boolean = false,
    val googleAccountEmail: String = "",
    val clipboardSharingEnabled: Boolean = false,
    val clipboardDisclosureAcknowledged: Boolean = false,
    val accessibilityDisclosureAcknowledged: Boolean = false,
    val installPackagesDisclosureAcknowledged: Boolean = false,
    val clipboardShareMode: ClipboardShareMode = ClipboardShareMode.UNSET,
    val clipboardTargetDeviceIds: Set<String> = emptySet(),
    val clipboardViaCellularEnabled: Boolean = false,
    val clipboardAccessibilityEnabled: Boolean = false,
    val clipboardSendNotificationEnabled: Boolean = false,
    val clipboardShizukuEnabled: Boolean = false,
    val clipboardAutoSendEnabled: Boolean = false,
    val clipboardImagesEnabled: Boolean = true,
    val clipboardPeers: List<PairedDeviceEntity> = emptyList(),
    val companionDeviceId: String = "",
    val showClipboardConfigDialog: Boolean = false,
    val clipboardConfigPeers: List<PairedDeviceEntity> = emptyList(),
    val fileTransferNotificationsEnabled: Boolean = false,
    val driveRelayNotificationsEnabled: Boolean = false,
    val noticesEnabled: Boolean = true,
    val notesNotificationsEnabled: Boolean = false,
    val liveTransferCapsuleEnabled: Boolean = false,
    val liveTransferShowQueueEnabled: Boolean = false,
    val appTheme: AppTheme = AppTheme.DEFAULT,
    val themeIconStyle: ThemeIconStyle = ThemeIconStyle.STANDARD,
    val kineticStyle: KineticStyle = KineticStyle.SPACE,
    val bulletinBoardStyle: BulletinBoardStyle = BulletinBoardStyle.DEFAULT,
    val pinRequiredEnabled: Boolean = false,
    val devicePin: String = "",
    val pinLockoutEnabled: Boolean = false,
    val pinError: String? = null,
    val pinIdleTimeout: PinIdleTimeout = PinIdleTimeout.FiveMinutes,
    val checkForUpdatesEnabled: Boolean = false,
    val checkForUpdatesIntervalUnit: UpdateCheckUnit = UpdateCheckUnit.Days,
    val checkForUpdatesIntervalAmount: Int = 1,
    val checkForUpdatesAmountText: String = "1",
    val enableServiceWatchdog: Boolean = true,
    val autoLaunchOnReboot: Boolean = true,
    val desktopLayoutMode: DesktopLayoutMode = DesktopLayoutMode.Compact,
    val desktopUiStyle: DesktopUiStyle = DesktopUiStyle.Standard,
    val dockIconEnabled: Boolean = false,
    val dockIconStyle: com.fileapex.platform.DockProgressStyle = com.fileapex.platform.DockProgressStyle.Bar,
    val googleAccountError: String? = null,
    val deviceDetailsDisplayPreferences: DeviceDetailsDisplayPreferences =
        DeviceDetailsDisplayPreferences.defaults(),
    val deviceDetailsAllowOverCellular: Boolean = false,
    val cellularEnabled: Boolean = false,
    val googleDriveRelayEnabled: Boolean = false,
    val driveRelayMaxMb: DriveRelayMaxMb = DriveRelayMaxMb.DEFAULT,
    val drivePurgeAfter72Hours: Boolean = true,
    val driveRelayEncryptionEnabled: Boolean = false,
    val allowRemoteFileDeletion: Boolean = false,
    val googleDriveAuthError: String? = null,
    val drivePurgeNowBusy: Boolean = false,
    val drivePurgeNowMessage: String? = null,
    val kineticSphereCleanMode: Boolean = false,
    val kineticSphereConnectedLinesEnabled: Boolean = true,
    val kineticSphereOrbitalRingsEnabled: Boolean = true,
    val kineticSpherePersistentWallpaperEnabled: Boolean = false,
    val collapsedSections: Set<String> = emptySet(),
    val showAdvancedSettings: Boolean = false,
    val tailscaleSetupExpanded: Boolean = false,
    val showAccessibilityRestrictedHelp: Boolean = false,
    val deviceNameBroadcasting: String = "",
    val deviceNameDraft: String = "",
    val deviceNamePeerLabels: List<PeerDeviceNameLabel> = emptyList(),
    val deviceNameClusterSync: String = "",
    val deviceNameError: String? = null,
    val deviceNameStatus: String? = null,
    val deviceNameSaveBusy: Boolean = false
)

class SettingsViewModel : ViewModel() {
    private val settings = FileApexServices.settings
    private val _uiState = MutableStateFlow(
        SettingsUiState(
            googleAccountLinkEnabled = settings.googleAccount.linked.value,
            googleAccountEmail = settings.googleAccount.email.value,
            clipboardSharingEnabled = settings.clipboard.sharingEnabled.value,
            clipboardDisclosureAcknowledged = settings.clipboard.disclosureAcknowledged.value,
            accessibilityDisclosureAcknowledged = settings.clipboard.accessibilityDisclosureAcknowledged.value,
            installPackagesDisclosureAcknowledged = settings.clipboard.installPackagesDisclosureAcknowledged.value,
            clipboardShareMode = settings.clipboard.shareMode.value,
            clipboardTargetDeviceIds = settings.clipboard.targetDeviceIds.value,
            companionDeviceId = settings.companion.deviceId.value,
            clipboardViaCellularEnabled = settings.clipboard.viaCellularEnabled.value,
            clipboardAccessibilityEnabled = settings.clipboard.accessibilityEnabled.value,
            clipboardSendNotificationEnabled = settings.clipboard.sendNotificationEnabled.value,
            clipboardShizukuEnabled = settings.clipboard.shizukuEnabled.value,
            clipboardAutoSendEnabled = settings.clipboard.autoSendEnabled.value,
            clipboardImagesEnabled = settings.clipboard.imagesEnabled.value,
            fileTransferNotificationsEnabled = settings.notifications.fileTransferEnabled.value,
            driveRelayNotificationsEnabled = settings.notifications.driveRelayEnabled.value,
            noticesEnabled = settings.noticeSettings.enabled.value,
            notesNotificationsEnabled = settings.notifications.notesEnabled.value,
            liveTransferCapsuleEnabled = settings.notifications.liveTransferCapsuleEnabled.value,
            liveTransferShowQueueEnabled = settings.notifications.liveTransferShowQueueEnabled.value,
            appTheme = settings.appearance.theme.value,
            themeIconStyle = settings.appearance.iconStyle.value,
            kineticStyle = settings.kinetic.style.value,
            bulletinBoardStyle = settings.appearance.bulletinBoardStyle.value,
            pinRequiredEnabled = settings.pin.requiredEnabled.value,
            devicePin = settings.pin.devicePin.value,
            pinLockoutEnabled = settings.pin.lockoutEnabled.value,
            pinIdleTimeout = settings.pin.idleTimeout.value,
            checkForUpdatesEnabled = settings.updateCheck.enabled.value,
            checkForUpdatesIntervalUnit = settings.updateCheck.intervalUnit.value,
            checkForUpdatesIntervalAmount = settings.updateCheck.intervalAmount.value,
            checkForUpdatesAmountText = settings.updateCheck.intervalAmount.value.toString(),
            enableServiceWatchdog = settings.background.serviceWatchdog.value,
            autoLaunchOnReboot = if (BootLaunchPreference.usesDesktopAutostart()) settings.desktop.autostart.value else settings.background.autoLaunchOnReboot.value,
            desktopLayoutMode = settings.desktop.layoutMode.value,
            desktopUiStyle = settings.desktop.uiStyle.value,
            dockIconEnabled = settings.dockIcon.enabled.value,
            dockIconStyle = settings.dockIcon.style.value,
            deviceDetailsDisplayPreferences = settings.deviceDetails.displayPreferences.value,
            deviceDetailsAllowOverCellular = settings.cellular.deviceDetailsAllowOverCellular.value,
            cellularEnabled = settings.cellular.enabled.value,
            googleDriveRelayEnabled = settings.driveRelay.enabled.value,
            driveRelayMaxMb = settings.driveRelay.maxMb.value,
            drivePurgeAfter72Hours = settings.driveRelay.purgeAfter72Hours.value,
            driveRelayEncryptionEnabled = settings.driveRelay.encryptionEnabled.value,
            allowRemoteFileDeletion =
                settings.bulletin.remoteFilePurgePreference.value == BulletinRemoteFilePurgePreference.ENABLED,
            kineticSphereCleanMode = settings.kinetic.sphereCleanMode.value,
            kineticSphereConnectedLinesEnabled = settings.kinetic.sphereConnectedLinesEnabled.value,
            kineticSphereOrbitalRingsEnabled = settings.kinetic.sphereOrbitalRingsEnabled.value,
            kineticSpherePersistentWallpaperEnabled = settings.kinetic.spherePersistentWallpaperEnabled.value,
            collapsedSections = settings.settingsGroups.collapsed.value,
            showAdvancedSettings = settings.settingsGroups.showAdvanced.value,
            tailscaleSetupExpanded = settings.tailscale.setupExpanded.value
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()
    private val clipboard = SettingsClipboardActions(_uiState, viewModelScope)
    private val updates = SettingsUpdateActions(_uiState)
    private val drive = SettingsDriveActions(_uiState, viewModelScope)
    private val deviceName = SettingsDeviceNameActions(_uiState, viewModelScope)
    private val google = SettingsGoogleActions(_uiState, viewModelScope)

    init {
        viewModelScope.launch {
            FileApexServices.awaitBootstrap()
            DeviceNamePeerLabelsStore.ensureLoaded()
            LocalDeviceNameStore.deviceName.collect { name ->
                _uiState.update { state ->
                    val syncedDraft = state.deviceNameDraft == state.deviceNameBroadcasting
                    state.copy(
                        deviceNameBroadcasting = name,
                        deviceNameDraft = if (syncedDraft) name else state.deviceNameDraft
                    )
                }
            }
        }
        viewModelScope.launch {
            DeviceNamePeerLabelsStore.labels.collect { labels ->
                _uiState.update { it.copy(deviceNamePeerLabels = labels) }
            }
        }
        viewModelScope.launch {
            settings.googleAccount.linked.collect {
                deviceName.refreshDeviceNameClusterSync()
            }
        }
        viewModelScope.launch {
            FileApexServices.awaitBootstrap()
            FileApexServices.deviceRepository.observeDevices().collect { devices ->
                _uiState.update { it.copy(clipboardPeers = devices) }
                deviceName.refreshDeviceNameClusterSync()
            }
        }
        SettingsStateMirror(_uiState, viewModelScope).start()
    }

    fun toggleSection(sectionId: String) {
        settings.settingsGroups.setExpanded(sectionId, sectionId in _uiState.value.collapsedSections)
    }

    fun setTailscaleSetupExpanded(expanded: Boolean) {
        settings.tailscale.setSetupExpanded(expanded)
        _uiState.update { it.copy(tailscaleSetupExpanded = expanded) }
    }

    fun setShowAdvancedSettings(show: Boolean) {
        settings.settingsGroups.setShowAdvanced(show)
        _uiState.update { it.copy(showAdvancedSettings = show) }
    }

    fun setKineticSphereCleanMode(enabled: Boolean) {
        settings.kinetic.setSphereCleanMode(enabled)
        _uiState.update { 
            it.copy(
                kineticSphereCleanMode = enabled,
                kineticSphereConnectedLinesEnabled = !enabled,
                kineticSphereOrbitalRingsEnabled = !enabled
            )
        }
    }

    fun setKineticSphereConnectedLinesEnabled(enabled: Boolean) {
        settings.kinetic.setSphereConnectedLinesEnabled(enabled)
        _uiState.update { it.copy(kineticSphereConnectedLinesEnabled = enabled) }
    }

    fun setKineticSphereOrbitalRingsEnabled(enabled: Boolean) {
        settings.kinetic.setSphereOrbitalRingsEnabled(enabled)
        _uiState.update { it.copy(kineticSphereOrbitalRingsEnabled = enabled) }
    }

    fun setKineticSpherePersistentWallpaperEnabled(enabled: Boolean) {
        settings.kinetic.setSpherePersistentWallpaperEnabled(enabled)
        _uiState.update { it.copy(kineticSpherePersistentWallpaperEnabled = enabled) }
    }

    val updateStatusMessage: StateFlow<String?> = AppUpdateCoordinator.statusMessage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val googleLinkStatus: StateFlow<String?> = GoogleLinkCoordinator.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setEnableServiceWatchdog(enabled: Boolean) {
        settings.background.setServiceWatchdog(enabled)
        ServiceWatchdog.onPreferenceChanged(enabled)
        _uiState.update { it.copy(enableServiceWatchdog = enabled) }
    }

    fun setAutoLaunchOnReboot(enabled: Boolean) {
        if (BootLaunchPreference.usesDesktopAutostart()) settings.desktop.setAutostart(enabled) else settings.background.setAutoLaunchOnReboot(enabled)
        BootLaunchPreference.onPreferenceChanged(enabled)
        _uiState.update { it.copy(autoLaunchOnReboot = enabled) }
    }

    fun setDesktopLayoutMode(mode: DesktopLayoutMode) {
        settings.desktop.setLayoutMode(mode)
        _uiState.update { it.copy(desktopLayoutMode = mode) }
    }

    fun setDesktopUiStyle(style: DesktopUiStyle) {
        settings.desktop.setUiStyle(style)
        _uiState.update { it.copy(desktopUiStyle = style) }
    }

    fun setDockIconEnabled(enabled: Boolean) {
        settings.dockIcon.setEnabled(enabled)
        _uiState.update { it.copy(dockIconEnabled = enabled) }
    }

    fun setDockIconStyle(style: com.fileapex.platform.DockProgressStyle) {
        settings.dockIcon.setStyle(style)
        _uiState.update { it.copy(dockIconStyle = style) }
    }

    fun setFileTransferNotifications(enabled: Boolean) {
        settings.notifications.setFileTransferEnabled(enabled)
        if (!enabled) {
            settings.notifications.setLiveTransferCapsuleEnabled(false)
        }
        _uiState.update {
            it.copy(
                fileTransferNotificationsEnabled = enabled,
                liveTransferCapsuleEnabled = if (enabled) it.liveTransferCapsuleEnabled else false
            )
        }
    }

    fun setDriveRelayNotifications(enabled: Boolean) {
        settings.notifications.setDriveRelayEnabled(enabled)
        if (enabled && com.fileapex.cloud.drive.GoogleDriveAuth.hasGrant()) {
            com.fileapex.platform.DriveRelayNotifier.onDriveEnabledAndGranted()
        }
        _uiState.update { it.copy(driveRelayNotificationsEnabled = enabled) }
    }

    fun setNotesNotifications(enabled: Boolean) {
        settings.notifications.setNotesEnabled(enabled)
        _uiState.update { it.copy(notesNotificationsEnabled = enabled) }
    }

    fun setLiveTransferCapsule(enabled: Boolean) {
        settings.notifications.setLiveTransferCapsuleEnabled(enabled)
        _uiState.update { it.copy(liveTransferCapsuleEnabled = enabled) }
    }

    fun setAppTheme(theme: AppTheme) {
        settings.appearance.setTheme(theme)
        _uiState.update { it.copy(appTheme = theme, themeIconStyle = settings.appearance.iconStyle.value) }
    }

    fun setThemeIconStyle(theme: AppTheme, style: ThemeIconStyle) {
        settings.appearance.setIconStyle(theme, style)
        _uiState.update { it.copy(themeIconStyle = settings.appearance.iconStyle.value) }
    }

    fun setKineticStyle(style: KineticStyle) {
        settings.kinetic.setStyle(style)
        _uiState.update { it.copy(kineticStyle = style) }
    }

    fun setBulletinBoardStyle(style: BulletinBoardStyle) {
        settings.appearance.setBulletinBoardStyle(style)
        _uiState.update { it.copy(bulletinBoardStyle = style) }
    }



    fun setPinRequired(enabled: Boolean) {
        settings.pin.setRequiredEnabled(enabled)
        val pin = settings.pin.devicePin.value
        _uiState.update {
            it.copy(
                pinRequiredEnabled = enabled,
                pinError = when {
                    enabled && pin.length < 4 -> AppI18n.t("enter_pin_4_8")
                    else -> null
                }
            )
        }
    }

    fun setDevicePin(pinValue: String) {
        settings.pin.setDevicePin(pinValue)
        val pin = settings.pin.devicePin.value
        if (settings.pin.requiredEnabled.value && pin.length < 4) {
            _uiState.update {
                it.copy(
                    devicePin = pin,
                    pinError = AppI18n.t("pin_must_4_8")
                )
            }
            return
        }
        _uiState.update { it.copy(devicePin = pin, pinError = null) }
    }

    fun setPinLockout(enabled: Boolean) {
        settings.pin.setLockoutEnabled(enabled)
        _uiState.update { it.copy(pinLockoutEnabled = enabled) }
    }

    fun setPinIdleTimeout(timeout: PinIdleTimeout) {
        settings.pin.setIdleTimeout(timeout)
        _uiState.update { it.copy(pinIdleTimeout = timeout) }
    }

    /** Force an immediate update check from repeated Settings version taps. */
    fun onVersionNumberEasterEgg() {
        AppUpdateCoordinator.checkNowManual().also { com.fileapex.notice.NoticeCoordinator.checkNow() }
    }

    fun setDeviceDetailsFieldVisible(fieldId: DeviceDetailsFieldId, visible: Boolean) {
        val current = _uiState.value.deviceDetailsDisplayPreferences.normalized()
        val updated = current.copy(
            fields = current.fields.map { pref ->
                if (pref.id == fieldId.name) pref.copy(visible = visible) else pref
            }
        )
        settings.deviceDetails.setDisplayPreferences(updated)
        _uiState.update { it.copy(deviceDetailsDisplayPreferences = updated) }
    }

    fun reorderDeviceDetailsFields(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        val current = _uiState.value.deviceDetailsDisplayPreferences.normalized()
        val mutable = current.fields.toMutableList()
        if (fromIndex !in mutable.indices || toIndex !in mutable.indices) return
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val updated = current.copy(fields = mutable)
        settings.deviceDetails.setDisplayPreferences(updated)
        _uiState.update { it.copy(deviceDetailsDisplayPreferences = updated) }
    }

    fun resetDeviceDetailsDisplayPreferences() {
        val defaults = DeviceDetailsDisplayPreferences.defaults()
        settings.deviceDetails.setDisplayPreferences(defaults)
        _uiState.update { it.copy(deviceDetailsDisplayPreferences = defaults) }
    }

    fun setDeviceDetailsAllowOverCellular(enabled: Boolean) {
        settings.cellular.setDeviceDetailsAllowOverCellular(enabled)
        _uiState.update { it.copy(deviceDetailsAllowOverCellular = enabled) }
        viewModelScope.launch {
            if (!settings.googleAccount.linked.value) {
                if (!enabled) DiagnosticsCloudRelay.stopInbox()
                return@launch
            }
            val uid = settings.googleAccount.uid.value
            val deviceId = loadLocalIdentity().deviceId
            cancellableCatching {
                DiagnosticsCloudRelay.syncCloudOptIn(uid, deviceId, enabled)
            }.onFailure { error ->
                println("SettingsViewModel: diagnostics cloud sync failed - ${error.message}")
            }
            if (enabled) {
                DiagnosticsCloudRelay.startInbox(uid, deviceId)
            } else {
                DiagnosticsCloudRelay.stopInbox()
            }
        }
    }

    fun setCellularEnabled(enabled: Boolean) {
        settings.cellular.setEnabled(enabled)
        _uiState.update { it.copy(cellularEnabled = enabled) }
        com.fileapex.cloud.drive.DriveRelayCoordinator.applySchedulerFromSettings()
    }

    fun setAllowRemoteFileDeletion(enabled: Boolean) {
        settings.bulletin.setRemoteFilePurgePreference(
            if (enabled) {
                BulletinRemoteFilePurgePreference.ENABLED
            } else {
                BulletinRemoteFilePurgePreference.DISABLED
            }
        )
        _uiState.update { it.copy(allowRemoteFileDeletion = enabled) }
    }

    fun setClipboardSharing(enabled: Boolean) = clipboard.setClipboardSharing(enabled)

    fun dismissClipboardConfigDialog() = clipboard.dismissClipboardConfigDialog()

    fun confirmClipboardConfig(mode: ClipboardShareMode, targetIds: Set<String>) = clipboard.confirmClipboardConfig(mode, targetIds)

    fun setClipboardDisclosureAcknowledged(acknowledged: Boolean) = clipboard.setClipboardDisclosureAcknowledged(acknowledged)

    fun setAccessibilityDisclosureAcknowledged(acknowledged: Boolean) = clipboard.setAccessibilityDisclosureAcknowledged(acknowledged)

    fun setInstallPackagesDisclosureAcknowledged(acknowledged: Boolean) = clipboard.setInstallPackagesDisclosureAcknowledged(acknowledged)

    fun setClipboardShareMode(mode: ClipboardShareMode) = clipboard.setClipboardShareMode(mode)

    fun setCompanionDevice(deviceId: String) = settings.companion.setDeviceId(deviceId)

    fun setClipboardTargetDevice(deviceId: String, selected: Boolean) = clipboard.setClipboardTargetDevice(deviceId, selected)

    fun setClipboardViaCellular(enabled: Boolean) = clipboard.setClipboardViaCellular(enabled)
    fun setClipboardAutoSend(enabled: Boolean) = clipboard.setClipboardAutoSend(enabled)
    fun setClipboardImages(enabled: Boolean) = clipboard.setClipboardImages(enabled)
    fun setClipboardAccessibility(enabled: Boolean) = clipboard.setClipboardAccessibility(enabled)
    fun setClipboardSendNotification(enabled: Boolean) = clipboard.setClipboardSendNotification(enabled)
    fun setClipboardShizuku(enabled: Boolean) = clipboard.setClipboardShizuku(enabled)
    fun dismissAccessibilityRestrictedHelp() = clipboard.dismissAccessibilityRestrictedHelp()

    fun openAccessibilityAppInfo() = clipboard.openAccessibilityAppInfo()

    fun openAccessibilitySystemSettings() = clipboard.openAccessibilitySystemSettings()

    fun sendClipboardNow() = clipboard.sendClipboardNow()

    fun setCheckForUpdates(enabled: Boolean) = updates.setCheckForUpdates(enabled)

    fun setCheckForUpdatesUnit(unit: UpdateCheckUnit) = updates.setCheckForUpdatesUnit(unit)

    fun setCheckForUpdatesAmountText(raw: String) = updates.setCheckForUpdatesAmountText(raw)

    fun setCheckForUpdatesWeekAmount(amount: Int) = updates.setCheckForUpdatesWeekAmount(amount)

    fun setGoogleDriveRelayEnabled(enabled: Boolean) = drive.setGoogleDriveRelayEnabled(enabled)

    fun setDriveRelayMaxMb(limit: DriveRelayMaxMb) = drive.setDriveRelayMaxMb(limit)

    fun setDriveRelayEncryptionEnabled(enabled: Boolean) = drive.setDriveRelayEncryptionEnabled(enabled)

    fun setDrivePurgeAfter72Hours(enabled: Boolean) = drive.setDrivePurgeAfter72Hours(enabled)

    fun purgeDriveRelayNow() = drive.purgeDriveRelayNow()

    fun onGoogleDriveAuthResult(granted: Boolean, errorMessage: String?) = drive.onGoogleDriveAuthResult(granted, errorMessage)

    fun setDeviceNameDraft(value: String) = deviceName.setDeviceNameDraft(value)

    fun saveDeviceName() = deviceName.saveDeviceName()

    /** Credential Manager / desktop OAuth returned a Google ID token. */
    fun onGoogleIdToken(idToken: String?, emailHint: String?, errorMessage: String?, startOver: Boolean = false) = google.onGoogleIdToken(idToken, emailHint, errorMessage, startOver)

    fun disableGoogleAccountLink() = google.disableGoogleAccountLink()
}
