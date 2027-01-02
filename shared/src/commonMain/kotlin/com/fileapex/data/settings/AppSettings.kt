package com.fileapex.data.settings

import com.fileapex.domain.diagnostics.DeviceDetailsDisplayPreferences
import kotlinx.coroutines.flow.StateFlow

interface AppSettings {
    /** Critical Notifications: the setting, the explanation flag and what was fetched. */
    val noticeSettings: com.fileapex.notice.NoticeSettingsStore





    val sharing: SharingSettingsStore
    val appearance: AppearanceSettings
    val onboarding: OnboardingSettings
    val background: BackgroundSettings
    val backup: BackupSettings
    val deviceDetails: DeviceDetailsSettings
    val friends: FriendsSettings
    val localKeys: LocalKeySettings
    val freestyle: FreestyleLayoutStore
    val pin: PinSettings
    val explorer: ExplorerSettings
    val desktop: DesktopSettings
    val kinetic: KineticSettings
    val cellular: CellularSettings
    val driveRelay: DriveRelaySettings
    val tailscale: TailscaleSettings
    val irohSwitches: IrohSwitches
    val cluster: ClusterSettings
    val googleAccount: GoogleAccountStore
    val clipboard: ClipboardSettingsStore
    val notifications: NotificationSettingsStore
    val dockIcon: DockIconSettingsStore
    val dropFiles: DropFilesSettingsStore
    val updateCheck: UpdateCheckStore
    val bulletin: BulletinSettings
    val explorerFavoritesStore: ExplorerFavoritesStore
    val appCacheExclusionsStore: AppCacheExclusionsStore
    val externalFolders: ExternalFolderStore
    val locationMenu: LocationMenuSettings
    val irohRelay: IrohRelaySettingsStore











    val settingsGroups: SettingsGroupStore







    /**
     * Saves the relay. A blank or invalid [url] saves nothing and turns the relay off; returns whether it is on.
     * Turning it off keeps the saved address and token for next time.
     */















    /** Hidden Simple Home link state: the choice time, the computer's grant and the phone's claim. */
    val pairLink: PairLinkSettings
    val push: PushSettings
    val motion: MotionSettings
    val companion: CompanionSettings
    val transferEffects: TransferEffectsSettings
    val textScale: TextScaleSettings
    val accent: AccentSettings
    val deviceIconSync: DeviceIconSyncSettings




























    fun checkForUpdatesIntervalMillis(): Long {
        return UpdateCheckFrequency.toMillis(
            updateCheck.intervalUnit.value,
            updateCheck.intervalAmount.value
        )
    }

    fun resetToDefaults()
}

expect fun createAppSettings(): AppSettings
