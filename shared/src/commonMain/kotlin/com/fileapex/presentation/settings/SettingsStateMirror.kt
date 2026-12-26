package com.fileapex.presentation.settings

import androidx.lifecycle.viewModelScope
import com.fileapex.di.FileApexServices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.fileapex.data.settings.BulletinRemoteFilePurgePreference
import com.fileapex.presentation.SettingsUiState
import kotlinx.coroutines.CoroutineScope

internal class SettingsStateMirror(
    private val _uiState: MutableStateFlow<SettingsUiState>,
    private val viewModelScope: CoroutineScope
) {
    private val settings = FileApexServices.settings

    fun start() {
        viewModelScope.launch {
            settings.clipboard.sharingEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardSharingEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.receiveEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardReceiveEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.disclosureAcknowledged.collect { ack ->
                _uiState.update { it.copy(clipboardDisclosureAcknowledged = ack) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.accessibilityDisclosureAcknowledged.collect { ack ->
                _uiState.update { it.copy(accessibilityDisclosureAcknowledged = ack) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.installPackagesDisclosureAcknowledged.collect { ack ->
                _uiState.update { it.copy(installPackagesDisclosureAcknowledged = ack) }
            }
        }
        viewModelScope.launch {
            settings.companion.deviceId.collect { id ->
                _uiState.update { it.copy(companionDeviceId = id) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.shareMode.collect { mode ->
                _uiState.update { it.copy(clipboardShareMode = mode) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.targetDeviceIds.collect { ids ->
                _uiState.update { it.copy(clipboardTargetDeviceIds = ids) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.viaCellularEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardViaCellularEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.accessibilityEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardAccessibilityEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.sendNotificationEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardSendNotificationEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.shizukuEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardShizukuEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.autoSendEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardAutoSendEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.clipboard.imagesEnabled.collect { enabled ->
                _uiState.update { it.copy(clipboardImagesEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.noticeSettings.enabled.collect { enabled ->
                _uiState.update { it.copy(noticesEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.notifications.notesEnabled.collect { enabled ->
                _uiState.update { it.copy(notesNotificationsEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.notifications.driveRelayEnabled.collect { enabled ->
                _uiState.update { it.copy(driveRelayNotificationsEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.kinetic.sphereCleanMode.collect { mode ->
                _uiState.update { it.copy(kineticSphereCleanMode = mode) }
            }
        }
        viewModelScope.launch {
            settings.kinetic.sphereConnectedLinesEnabled.collect { enabled ->
                _uiState.update { it.copy(kineticSphereConnectedLinesEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.kinetic.sphereOrbitalRingsEnabled.collect { enabled ->
                _uiState.update { it.copy(kineticSphereOrbitalRingsEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.kinetic.spherePersistentWallpaperEnabled.collect { enabled ->
                _uiState.update { it.copy(kineticSpherePersistentWallpaperEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settings.settingsGroups.collapsed.collect { collapsed ->
                _uiState.update { it.copy(collapsedSections = collapsed) }
            }
        }
        viewModelScope.launch {
            settings.settingsGroups.showAdvanced.collect { show ->
                _uiState.update { it.copy(showAdvancedSettings = show) }
            }
        }
        viewModelScope.launch {
            settings.tailscale.setupExpanded.collect { expanded ->
                _uiState.update { it.copy(tailscaleSetupExpanded = expanded) }
            }
        }
        viewModelScope.launch {
            settings.bulletin.remoteFilePurgePreference.collect { preference ->
                _uiState.update {
                    it.copy(
                        allowRemoteFileDeletion = preference == BulletinRemoteFilePurgePreference.ENABLED
                    )
                }
            }
        }
        viewModelScope.launch {
            settings.appearance.bulletinBoardStyle.collect { style ->
                _uiState.update { it.copy(bulletinBoardStyle = style) }
            }
        }
        viewModelScope.launch {
            settings.appearance.iconStyle.collect { style ->
                _uiState.update { it.copy(themeIconStyle = style) }
            }
        }
        viewModelScope.launch {
            settings.kinetic.style.collect { style ->
                _uiState.update { it.copy(kineticStyle = style) }
            }
        }
        viewModelScope.launch {
            settings.desktop.layoutMode.collect { mode ->
                _uiState.update { it.copy(desktopLayoutMode = mode) }
            }
        }
        viewModelScope.launch {
            settings.desktop.uiStyle.collect { style ->
                _uiState.update { it.copy(desktopUiStyle = style) }
            }
        }
        viewModelScope.launch {
            settings.appearance.theme.collect { theme ->
                _uiState.update { it.copy(appTheme = theme) }
            }
        }
    }
}
