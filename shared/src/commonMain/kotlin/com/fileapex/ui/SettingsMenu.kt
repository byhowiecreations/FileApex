package com.fileapex.ui

enum class SettingsMenuSection(val id: String, val collapsible: Boolean = true) {
    Appearance("appearance"),
    SyncNotifications("sync_notifications"),
    DevicesConnectivity("devices_connectivity"),
    Security("security_privacy"),
    SystemApp("system_app"),
    /** Plain rows under the advanced switch; not a folding section and without a title. */
    Utility("utility", collapsible = false);

    fun titleKey(): String = if (collapsible) id else ""
}

object SettingsMenuIds {
    const val DEVICE_NAME = "device_name"
    const val LANGUAGE = "language"
    const val CHECK_FOR_UPDATES = "check_for_updates"
    const val DOCK_ICON = "dock_icon"
    const val DROP_FILES = "drop_files"
    const val SHARE_PORT = "share_port"
    const val SHARE_TARGETS = "share_targets"
    const val SHARED_DRIVES = "shared_drives"
    const val REPORT_ISSUE = "report_issue"
    const val BACKGROUND_PERSISTENCE = "background_persistence"
    const val AUTO_LAUNCH = "auto_launch"
    const val BACKGROUND_SERVICE = "background_service"
    const val MANAGE_PLACES = "manage_places"
    const val TAILSCALE = "tailscale"
    const val IROH = "iroh"
    const val DRIVE_RELAY = "drive_relay"
    const val THEMES = "themes"
    const val TRANSFER_ANIMATIONS = "transfer_animations"
    const val BULLETIN_BOARD = "bulletin_board"
    const val BACKUP_SYNC = "backup_sync"
    const val NOTIFICATIONS = "notifications"
    const val CLIPBOARD = "clipboard"
    const val COMPANION = "companion"
    const val GROUPS = "groups"
    const val DEVICE_DETAILS = "device_details"
    const val DESKTOP_LAYOUT = "desktop_layout"
    const val WINDOWS_DESIGN = "windows_design"
    const val PIN_REQUIRED = "pin_required"
    const val GOOGLE_ACCOUNT = "google_account"
    const val SHARE_LINK = "share_link"
    const val FULL_DISK_ACCESS = "full_disk_access"
    const val LEAVE_CLUSTER = "leave_cluster"
}

data class SettingsMenuEntry(
    val section: SettingsMenuSection,
    val id: String
)

fun settingsMenuEntries(
    playStoreBuild: Boolean,
    desktopFileSelection: Boolean,
    deviceNamePage: Boolean,
    windowsFluent: Boolean,
    backupSync: Boolean = false,
    googleCloud: Boolean = true,
    tailscale: Boolean = true,
    iroh: Boolean = false,
    /** Friends and other groups; false where the friends engine is not built in. */
    groups: Boolean = false,
    /** Link sharing is in this build; its page is where the owner accepts or declines the relay. */
    shareLink: Boolean = false,
    /** Windows and Linux can start the app at sign-in; the desktop menu otherwise hides the row. */
    autoLaunchOnDesktop: Boolean = false,
    /** The Mac asks for Full Disk Access in System Settings; no other platform has it. */
    fullDiskAccess: Boolean = false,
    /** The Mac Dock icon can show transfer progress and a badge; no other platform has it. */
    dockIcon: Boolean = false,
    /** Linux can run FileApex as a background service with no window; no other platform has it. */
    backgroundService: Boolean = false,
    /** The desktop Drop Files box can open from a file drag; only the Mac builds it so far. */
    dropFiles: Boolean = false,
    /** The desktop can change the port other devices reach it on; Android always serves on 8080. */
    sharePort: Boolean = false,
    /** Android keeps its service alive through Doze with a watchdog; iOS decides when an app runs. */
    backgroundPersistence: Boolean = true,
    /** iOS cannot start an app at boot or sign-in. */
    bootLaunch: Boolean = true,
    /** The iPhone app reaches only its own folder, so there are no other places to manage. */
    managePlaces: Boolean = true,
    /** Desktop and Android animate an arriving file; the iPhone app has no such animation to choose. */
    transferAnimations: Boolean = true,
    /** The desktop can share its other drives with paired devices; Android has no drive list yet. */
    sharedDrives: Boolean = false,
    /** Android lets the owner pick and order the devices in the share sheet and the launcher shortcuts. */
    shareTargets: Boolean = false,
    /** When false, advanced rows are left out unless they are in use (see [inUseAdvancedIds]). */
    showAdvanced: Boolean = true,
    inUseAdvancedIds: Set<String> = emptySet(),
    /** True when the active theme renders a movable desktop navigation bar (rail or bottom bar). */
    navPosition: Boolean = true
): List<SettingsMenuEntry> {
    val entries = mutableListOf<SettingsMenuEntry>()
    fun add(section: SettingsMenuSection, id: String) {
        entries += SettingsMenuEntry(section, id)
    }

    add(SettingsMenuSection.Appearance, SettingsMenuIds.THEMES)
    if (transferAnimations) add(SettingsMenuSection.Appearance, SettingsMenuIds.TRANSFER_ANIMATIONS)
    if (desktopFileSelection && navPosition) add(SettingsMenuSection.Appearance, SettingsMenuIds.DESKTOP_LAYOUT)
    if (windowsFluent) add(SettingsMenuSection.Appearance, SettingsMenuIds.WINDOWS_DESIGN)
    if (dockIcon) add(SettingsMenuSection.Appearance, SettingsMenuIds.DOCK_ICON)

    if (backupSync) add(SettingsMenuSection.SyncNotifications, SettingsMenuIds.BACKUP_SYNC)
    add(SettingsMenuSection.SyncNotifications, SettingsMenuIds.COMPANION)
    add(SettingsMenuSection.SyncNotifications, SettingsMenuIds.CLIPBOARD)
    add(SettingsMenuSection.SyncNotifications, SettingsMenuIds.BULLETIN_BOARD)
    if (groups) add(SettingsMenuSection.SyncNotifications, SettingsMenuIds.GROUPS)
    add(SettingsMenuSection.SyncNotifications, SettingsMenuIds.NOTIFICATIONS)

    if (deviceNamePage) add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.DEVICE_NAME)
    add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.DEVICE_DETAILS)
    if (sharePort) add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.SHARE_PORT)
    if (shareTargets) add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.SHARE_TARGETS)
    if (sharedDrives) add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.SHARED_DRIVES)
    if (tailscale) add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.TAILSCALE)
    if (iroh) add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.IROH)
    if (googleCloud) add(SettingsMenuSection.DevicesConnectivity, SettingsMenuIds.DRIVE_RELAY)

    add(SettingsMenuSection.Security, SettingsMenuIds.PIN_REQUIRED)
    if (shareLink) add(SettingsMenuSection.Security, SettingsMenuIds.SHARE_LINK)
    if (googleCloud) add(SettingsMenuSection.Security, SettingsMenuIds.GOOGLE_ACCOUNT)
    if (fullDiskAccess) add(SettingsMenuSection.Security, SettingsMenuIds.FULL_DISK_ACCESS)
    add(SettingsMenuSection.Security, SettingsMenuIds.LEAVE_CLUSTER)

    add(SettingsMenuSection.SystemApp, SettingsMenuIds.LANGUAGE)
    if (managePlaces) add(SettingsMenuSection.SystemApp, SettingsMenuIds.MANAGE_PLACES)
    if (!desktopFileSelection && backgroundPersistence) add(SettingsMenuSection.SystemApp, SettingsMenuIds.BACKGROUND_PERSISTENCE)
    if (if (desktopFileSelection) autoLaunchOnDesktop else bootLaunch) add(SettingsMenuSection.SystemApp, SettingsMenuIds.AUTO_LAUNCH)
    if (backgroundService) add(SettingsMenuSection.SystemApp, SettingsMenuIds.BACKGROUND_SERVICE)
    if (dropFiles) add(SettingsMenuSection.SystemApp, SettingsMenuIds.DROP_FILES)
    if (!playStoreBuild) add(SettingsMenuSection.SystemApp, SettingsMenuIds.CHECK_FOR_UPDATES)

    add(SettingsMenuSection.Utility, SettingsMenuIds.REPORT_ISSUE)
    return entries.filter { showAdvanced || it.id !in ADVANCED_IDS || it.id in inUseAdvancedIds }
}

/** What this build and platform offer: the one place that decides which rows the menu and the settings search see. */
data class SettingsMenuOptions(
    val playStoreBuild: Boolean = false,
    val desktopFileSelection: Boolean = false,
    val deviceNamePage: Boolean = true,
    val windowsFluent: Boolean = false,
    val backupSync: Boolean = false,
    val googleCloud: Boolean = true,
    val tailscale: Boolean = true,
    val iroh: Boolean = false,
    val groups: Boolean = false,
    val shareLink: Boolean = false,
    val autoLaunchOnDesktop: Boolean = false,
    val fullDiskAccess: Boolean = false,
    val dockIcon: Boolean = false,
    val backgroundService: Boolean = false,
    val dropFiles: Boolean = false,
    val sharePort: Boolean = false,
    val backgroundPersistence: Boolean = true,
    val bootLaunch: Boolean = true,
    val managePlaces: Boolean = true,
    val transferAnimations: Boolean = true,
    val sharedDrives: Boolean = false,
    val shareTargets: Boolean = false,
    val showAdvancedSettings: Boolean = true,
    val inUseAdvancedIds: Set<String> = emptySet(),
    val navPosition: Boolean = true
) {
    /** The menu rows; search asks with [showAdvanced] true so it can point at advanced rows the menu hides. */
    fun entries(showAdvanced: Boolean = showAdvancedSettings): List<SettingsMenuEntry> = settingsMenuEntries(
        playStoreBuild = playStoreBuild,
        desktopFileSelection = desktopFileSelection,
        deviceNamePage = deviceNamePage,
        windowsFluent = windowsFluent,
        backupSync = backupSync,
        googleCloud = googleCloud,
        tailscale = tailscale,
        iroh = iroh,
        groups = groups,
        shareLink = shareLink,
        autoLaunchOnDesktop = autoLaunchOnDesktop,
        fullDiskAccess = fullDiskAccess,
        dockIcon = dockIcon,
        backgroundService = backgroundService,
        dropFiles = dropFiles,
        sharePort = sharePort,
        backgroundPersistence = backgroundPersistence,
        bootLaunch = bootLaunch,
        managePlaces = managePlaces,
        transferAnimations = transferAnimations,
        sharedDrives = sharedDrives,
        shareTargets = shareTargets,
        showAdvanced = showAdvanced,
        inUseAdvancedIds = inUseAdvancedIds,
        navPosition = navPosition
    )
}

/**
 * Rows kept out of the menu until "Show advanced settings" is on. A row that is in use (Tailscale signed in, Iroh on,
 * a PIN set, Drive Relay or backup running) stays visible so nothing that works disappears.
 */
val ADVANCED_IDS: Set<String> = setOf(
    SettingsMenuIds.TAILSCALE,
    SettingsMenuIds.IROH,
    SettingsMenuIds.SHARE_TARGETS,
    SettingsMenuIds.DRIVE_RELAY,
    SettingsMenuIds.PIN_REQUIRED,
    SettingsMenuIds.GOOGLE_ACCOUNT,
    SettingsMenuIds.LEAVE_CLUSTER
)
