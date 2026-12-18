package com.fileapex.ui

import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.mutableStateOf

/**
 * Which settings page is open. The activity's view model holds it, not the composable, because the screen is hosted
 * in two places (compact route and wide layout) and rotating or folding moves it from one to the other.
 */
internal class SettingsNavigationState : androidx.lifecycle.ViewModel() {
    val page = mutableStateOf(SettingsPage.Root)
    val searchQuery = mutableStateOf("")

    /** The root list's scroll, so coming back from a sub-page lands where the user left. */
    val rootScroll = androidx.compose.foundation.ScrollState(0)
}

internal enum class SettingsPage(val parent: SettingsPage?) {
    Root(null),
    OnboardingPermissions(Root),
    CheckForUpdates(Root),
    PinRequired(Root),
    BackgroundPersistence(Root),
    AutoLaunchOnReboot(Root),
    Notifications(Root),
    BroadcastNotifications(Notifications),
    FileTransferNotifications(Notifications),
    Themes(Root),
    TransferAnimations(Root),
    BulletinBoard(Root),
    BulletinBoardStyles(BulletinBoard),
    Companion(Root),
    Clipboard(Root),
    ClipboardAccessibility(Clipboard),
    ClipboardShareTargets(Clipboard),
    ClipboardDiagnostics(Clipboard),
    DeviceDetails(Root),
    GoogleAccount(Root),
    RemoteFileDeletion(BulletinBoard),
    BackupSync(Root),
    DesktopLayout(Root),
    WindowsDesign(Root),
    DockIcon(Root),
    DropFiles(Root),
    SharePort(Root),
    ShareTargets(Root),
    SharedDrives(Root),
    BackgroundService(Root),
    ManagePlaces(Root),
    Language(Root),
    DeviceName(Root),
    Tailscale(Root),
    Iroh(Root),
    Groups(Root),
    ShareLink(Root),
    FullDiskAccess(Root),
    LeaveClusterWipe(Root),
    About(Root)
}

/** Settings pages other screens can open directly. */
enum class SettingsDeepLink { Clipboard, Tailscale, Notifications, BroadcastNotifications, OnboardingPermissions, BackupSync }

internal fun settingsPageFor(link: SettingsDeepLink): SettingsPage = when (link) {
    SettingsDeepLink.Clipboard -> SettingsPage.Clipboard
    SettingsDeepLink.Tailscale -> SettingsPage.Tailscale
    SettingsDeepLink.Notifications -> SettingsPage.Notifications
    SettingsDeepLink.BroadcastNotifications -> SettingsPage.BroadcastNotifications
    SettingsDeepLink.OnboardingPermissions -> SettingsPage.OnboardingPermissions
    SettingsDeepLink.BackupSync -> SettingsPage.BackupSync
}

enum class SettingsScreenLayoutMode {
    /** Phone / compact: teal top bar scaffold. */
    FullScreen,
    /** Wide navigation rail: white pane header matching Devices list pane. */
    ListPane,
    /** Compact primary shell: pane title band on root, section header on sub-pages. */
    CompactShell
}

/** The page a Settings row opens, or null for a row that opens no page (Report an issue opens a dialog). */
internal fun settingsPageFor(id: String): SettingsPage? = when (id) {
    SettingsMenuIds.DEVICE_NAME -> SettingsPage.DeviceName
    SettingsMenuIds.LANGUAGE -> SettingsPage.Language
    SettingsMenuIds.CHECK_FOR_UPDATES -> SettingsPage.CheckForUpdates
    SettingsMenuIds.BACKUP_SYNC -> SettingsPage.BackupSync
    SettingsMenuIds.BACKGROUND_PERSISTENCE -> SettingsPage.BackgroundPersistence
    SettingsMenuIds.AUTO_LAUNCH -> SettingsPage.AutoLaunchOnReboot
    SettingsMenuIds.TAILSCALE -> SettingsPage.Tailscale
    SettingsMenuIds.IROH -> SettingsPage.Iroh
    SettingsMenuIds.DRIVE_RELAY -> SettingsPage.GoogleAccount
    SettingsMenuIds.THEMES -> SettingsPage.Themes
    SettingsMenuIds.TRANSFER_ANIMATIONS -> SettingsPage.TransferAnimations
    SettingsMenuIds.BULLETIN_BOARD -> SettingsPage.BulletinBoard
    SettingsMenuIds.NOTIFICATIONS -> SettingsPage.Notifications
    SettingsMenuIds.COMPANION -> SettingsPage.Companion
    SettingsMenuIds.CLIPBOARD -> SettingsPage.Clipboard
    SettingsMenuIds.GROUPS -> SettingsPage.Groups
    SettingsMenuIds.DEVICE_DETAILS -> SettingsPage.DeviceDetails
    SettingsMenuIds.DESKTOP_LAYOUT -> SettingsPage.DesktopLayout
    SettingsMenuIds.WINDOWS_DESIGN -> SettingsPage.WindowsDesign
    SettingsMenuIds.DOCK_ICON -> SettingsPage.DockIcon
    SettingsMenuIds.DROP_FILES -> SettingsPage.DropFiles
    SettingsMenuIds.SHARE_PORT -> SettingsPage.SharePort
    SettingsMenuIds.SHARE_TARGETS -> SettingsPage.ShareTargets
    SettingsMenuIds.SHARED_DRIVES -> SettingsPage.SharedDrives
    SettingsMenuIds.BACKGROUND_SERVICE -> SettingsPage.BackgroundService
    SettingsMenuIds.MANAGE_PLACES -> SettingsPage.ManagePlaces
    SettingsMenuIds.PIN_REQUIRED -> SettingsPage.PinRequired
    SettingsMenuIds.GOOGLE_ACCOUNT -> SettingsPage.GoogleAccount
    SettingsMenuIds.SHARE_LINK -> SettingsPage.ShareLink
    SettingsMenuIds.FULL_DISK_ACCESS -> SettingsPage.FullDiskAccess
    SettingsMenuIds.LEAVE_CLUSTER -> SettingsPage.LeaveClusterWipe
    else -> null
}
