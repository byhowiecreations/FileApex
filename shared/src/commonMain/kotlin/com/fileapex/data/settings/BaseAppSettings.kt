package com.fileapex.data.settings

import com.fileapex.domain.diagnostics.DeviceDetailsDisplayPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Platform-agnostic key/value persistence for [BaseAppSettings].
 */
interface SettingsKvStore {
    fun contains(key: String): Boolean
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getString(key: String, default: String): String
    fun putString(key: String, value: String)
    fun getInt(key: String, default: Int): Int
    fun putInt(key: String, value: Int)
    fun getLong(key: String, default: Long): Long
    fun putLong(key: String, value: Long)
    fun clear()
    fun keys(prefix: String): List<String>
    fun remove(key: String)
}

/**
 * Shared AppSettings logic, Android/Desktop only supply a [SettingsKvStore].
 */
class BaseAppSettings(
    private val store: SettingsKvStore,
    /** True when this install ran an earlier version (platform checks for its database file). */
    existingInstall: Boolean = false
) : AppSettings {
    override val googleAccount = GoogleAccountStore(store)
    override val clipboard = ClipboardSettingsStore(store)
    override val notifications = NotificationSettingsStore(store)
    override val dockIcon = DockIconSettingsStore(store)
    override val dropFiles = DropFilesSettingsStore(store)
    override val sharing = SharingSettingsStore(store)
    override val appearance = AppearanceSettings(store, existingInstall)
    override val onboarding = OnboardingSettings(store)
    override val background = BackgroundSettings(store)
    override val backup = BackupSettings(store)
    override val deviceDetails = DeviceDetailsSettings(store)
    override val friends = FriendsSettings(store)
    override val localKeys = LocalKeySettings(store)
    override val freestyle = FreestyleLayoutStore(store)
    override val pin = PinSettings(store)
    override val explorer = ExplorerSettings(store)
    override val desktop = DesktopSettings(store)
    override val kinetic = KineticSettings(store)
    override val cellular = CellularSettings(store)
    override val driveRelay = DriveRelaySettings(store)
    override val tailscale = TailscaleSettings(store)
    override val irohSwitches = IrohSwitches(store)
    override val cluster = ClusterSettings(store)

    override val updateCheck = UpdateCheckStore(store)
    override val explorerFavoritesStore = ExplorerFavoritesStore(store)
    override val appCacheExclusionsStore = AppCacheExclusionsStore(store)
    override val externalFolders = ExternalFolderStore(store)
    override val locationMenu = LocationMenuSettings(store)

    override val pairLink = PairLinkSettings(store)
    override val push = PushSettings(store)
    override val motion = MotionSettings(store)
    override val companion = CompanionSettings(store)
    override val transferEffects = TransferEffectsSettings(store)
    override val textScale = TextScaleSettings(store)
    override val accent = AccentSettings(store)
    override val deviceIconSync = DeviceIconSyncSettings(store)
    override val noticeSettings = com.fileapex.notice.NoticeSettingsStore(store)





    override val settingsGroups = SettingsGroupStore(store)
    override val irohRelay = IrohRelaySettingsStore(store)





    override val bulletin = BulletinSettings(store)



































































































    override fun resetToDefaults() {
        val welcomeTutorialWasShown = onboarding.welcomeTutorialWasShown()
        store.clear()
        noticeSettings.reload()
        onboarding.restoreAfterClear(welcomeTutorialWasShown)
        googleAccount.forgetInMemory()
        clipboard.forgetInMemory()
        notifications.forgetInMemory()
        dockIcon.forgetInMemory()
        dropFiles.forgetInMemory()
        sharing.forgetInMemory()
        pin.forgetInMemory()
        explorer.forgetInMemory()
        desktop.forgetInMemory()
        kinetic.forgetInMemory()
        cellular.forgetInMemory()
        driveRelay.forgetInMemory()
        tailscale.forgetInMemory()
        irohSwitches.forgetInMemory()
        cluster.forgetInMemory()
        updateCheck.forgetInMemory()
        explorerFavoritesStore.forgetInMemory()
        externalFolders.forgetInMemory()
        locationMenu.forgetInMemory()
        companion.forgetInMemory()
        pairLink.clear()
        appearance.forgetInMemory()
        background.forgetInMemory()
        backup.forgetInMemory()
        deviceDetails.forgetInMemory()
        friends.forgetInMemory()
        localKeys.forgetInMemory()
        bulletin.forgetInMemory()
        freestyle.forgetInMemory()
        settingsGroups.reset()
        irohRelay.reload()
    }

    companion object {
        /** Never kept in clear text: [SealingKvStore] seals these with the platform's secret store. */
        val SECRET_KEYS: Set<String> = setOf(
            KEY_CLIPBOARD_PRIVATE_KEY, KEY_DIAGNOSTICS_PRIVATE_KEY, KEY_IROH_SECRET_KEY,
            KEY_DEVICE_PIN, KEY_TAILSCALE_AUTH_KEY, KEY_IROH_RELAY_TOKEN, KEY_FRIENDS_SECRET_KEY, KEY_DB_FIELD_KEY, KEY_CLUSTER_RECORD_KEY
        )

        const val KEY_GOOGLE = "google_account_link"
        const val KEY_GOOGLE_EMAIL = "google_account_email"
        const val KEY_GOOGLE_UID = "google_account_uid"
        const val KEY_GOOGLE_RESTORE_PENDING = "google_restore_pending"
        const val KEY_GOOGLE_BACKUP_EMAIL_HINT = "google_backup_email_hint"
        const val KEY_MULTI_COPY_INTRO = "multi_copy_intro_ack"
        const val KEY_CLIPBOARD_SHARING = "clipboard_sharing_enabled"
        const val KEY_CLIPBOARD_RECEIVE = "clipboard_receive_enabled"
        const val KEY_CLIPBOARD_DISCLOSURE_ACK = "clipboard_disclosure_acknowledged"
        const val KEY_ACCESSIBILITY_DISCLOSURE_ACK = "accessibility_disclosure_acknowledged"
        const val KEY_INSTALL_PACKAGES_DISCLOSURE_ACK = "install_packages_disclosure_acknowledged"
        const val KEY_CLIPBOARD_SHARE_MODE = "clipboard_share_mode"
        const val KEY_CLIPBOARD_TARGET_DEVICES = "clipboard_target_device_ids"
        const val KEY_CLIPBOARD_TARGET_CONFIGURED = "clipboard_target_configured"
        /** Written before 0.24.6, when one switch covered both directions and a prompt asked for it. Read once, by [ClipboardSettingsStore]. */
        const val KEY_CLIPBOARD_OPT_IN_PROMPT_SHOWN = "clipboard_opt_in_prompt_shown"
        const val KEY_CLIPBOARD_VIA_CELLULAR = "clipboard_via_cellular"
        const val KEY_CLIPBOARD_ACCESSIBILITY = "clipboard_accessibility"
        const val KEY_CLIPBOARD_SEND_NOTIFICATION = "clipboard_send_notification"
        const val KEY_CLIPBOARD_SHIZUKU = "clipboard_shizuku"
        const val KEY_CLIPBOARD_AUTO_SEND = "clipboard_auto_send"
        const val KEY_CLIPBOARD_IMAGES = "clipboard_images_enabled"
        const val KEY_APP_LANGUAGE = "app_language"
        const val KEY_CLIPBOARD_PRIVATE_KEY = "clipboard_private_key_b64"
        const val KEY_TRANSFER_NOTIFICATIONS = "file_transfer_notifications"
        const val KEY_DRIVE_RELAY_NOTIFICATIONS = "drive_relay_notifications_enabled"
        const val KEY_NOTES_NOTIFICATIONS = "notes_notifications_enabled"
        const val KEY_NOTES_NOTIFICATION_PROMPT_SHOWN = "notes_notification_prompt_shown"
        const val KEY_BULLETIN_REMOTE_FILE_PURGE = "bulletin_remote_file_purge_preference"
        const val KEY_LIVE_TRANSFER_CAPSULE = "live_transfer_capsule_enabled"
        const val KEY_LIVE_TRANSFER_SHOW_QUEUE = "live_transfer_show_queue_enabled"
        const val KEY_APP_THEME = "app_theme"
        const val KEY_NOTIFICATION_BROADCAST_ENABLED = "notification_broadcast_enabled"
        const val KEY_NOTIFICATION_BROADCAST_TARGET = "notification_broadcast_target"
        const val KEY_NOTIFICATION_BROADCAST_CODES = "notification_broadcast_codes"
        const val KEY_NOTIFICATION_BROADCAST_DISMISSAL = "notification_broadcast_dismissal"
        const val KEY_NOTIFICATION_DISCLOSURE_ACCEPTED = "notification_disclosure_accepted"
        const val KEY_DEVICE_NOTIFICATION_POPUPS = "device_notification_popups"
        const val KEY_NOTIFICATION_BROADCAST_APPS = "notification_broadcast_apps"
        const val KEY_SIMPLE_ACTIVE_DEVICE_ID = "simple_active_device_id"
        const val KEY_OTHER_THEMES_HINT_SHOWN = "other_themes_hint_shown"
        const val KEY_WELCOME_TUTORIAL_SHOWN = "welcome_tutorial_shown"
        const val KEY_THEME_DEFAULT_MIGRATED = "theme_default_migrated"
        const val KEY_KINETIC_STYLE = "kinetic_style"
        const val KEY_BULLETIN_BOARD_STYLE = "bulletin_board_style"
        const val KEY_KINETIC_SPHERE_CLEAN_MODE = "kinetic_sphere_clean_mode"
        const val KEY_KINETIC_SPHERE_CONNECTED_LINES = "kinetic_sphere_connected_lines"
        const val KEY_KINETIC_SPHERE_ORBITAL_RINGS = "kinetic_sphere_orbital_rings"
        const val KEY_KINETIC_POSITION_GUIDES = "kinetic_position_guides"
        const val KEY_KINETIC_SPHERE_PERSISTENT_WALLPAPER = "kinetic_sphere_persistent_wallpaper"
        const val KEY_FREESTYLE_CARD_OPTIONS_X = "freestyle_card_options_x"
        const val KEY_FREESTYLE_CARD_OPTIONS_Y = "freestyle_card_options_y"
        const val KEY_FREESTYLE_CARD_VERTICAL_OPTIONS_X = "freestyle_card_vert_options_x"
        const val KEY_FREESTYLE_CARD_VERTICAL_OPTIONS_Y = "freestyle_card_vert_options_y"
        const val KEY_FREESTYLE_TILE_OPTIONS_X = "freestyle_tile_options_x"
        const val KEY_FREESTYLE_TILE_OPTIONS_Y = "freestyle_tile_options_y"
        const val KEY_FREESTYLE_LAYOUT_MODE = "freestyle_layout_mode"
        const val KEY_FREESTYLE_EDIT_TUTORIAL_SHOWN = "freestyle_edit_tutorial_shown"
        const val KEY_FREESTYLE_CARD_MENU_ORDERS = "freestyle_card_menu_orders"
        const val KEY_FREESTYLE_CARD_VERTICAL_MENU_ORDERS = "freestyle_card_vert_menu_orders"
        const val KEY_FREESTYLE_TILE_MENU_ORDERS = "freestyle_tile_menu_orders"
        const val KEY_FREESTYLE_OPTIONS_MENU_ORDER = "freestyle_options_menu_order"
        const val KEY_FREESTYLE_CARD_PINNED_ACTIONS = "freestyle_card_pinned_actions"
        const val KEY_FREESTYLE_CARD_VERTICAL_PINNED_ACTIONS = "freestyle_card_vert_pinned_actions"
        const val KEY_FREESTYLE_TILE_PINNED_ACTIONS = "freestyle_tile_pinned_actions"


        const val KEY_PIN_REQUIRED = "pin_required"
        const val KEY_PIN_LOCKOUT = "pin_lockout"
        const val KEY_DEVICE_PIN = "device_pin"
        const val KEY_PIN_IDLE_TIMEOUT = "pin_idle_timeout"
        const val KEY_CHECK_FOR_UPDATES = "auto_update"
        const val KEY_UPDATE_UNIT = "auto_update_unit"
        const val KEY_UPDATE_AMOUNT = "auto_update_amount"
        const val KEY_LAST_UPDATE_CHECK = "last_update_check_epoch_ms"
        const val KEY_SKIPPED_UPDATE_VERSION = "skipped_update_version"
        const val KEY_SERVICE_WATCHDOG = "enable_service_watchdog"
        const val KEY_AUTO_LAUNCH_ON_REBOOT = "auto_launch_on_reboot"
        const val KEY_DOCK_ICON_ENABLED = "dock_icon_enabled"
        const val KEY_DOCK_ICON_STYLE = "dock_icon_style"
        const val KEY_DROP_FILES_DRAG_MODE = "drop_files_drag_mode"
        const val KEY_DROP_FILES_SHOW_DELAY_MS = "drop_files_show_delay_ms"
        const val KEY_DROP_FILES_CLOSE_WHEN_DRAG_ENDS = "drop_files_close_when_drag_ends"
        const val KEY_DROP_FILES_DRAG_OUT_MOVES = "drop_files_drag_out_moves"
        const val KEY_TRAY_MENU_STYLE = "tray_menu_style"
        const val KEY_DESKTOP_AUTOSTART = "desktop_autostart"
        const val KEY_DESKTOP_CLOSE_TO_TRAY = "desktop_close_to_tray"
        const val KEY_DEVICE_ORDER = "device_order_ids"
        const val KEY_DEVICE_ORDER_UPDATED_AT = "device_order_updated_at_epoch_ms"
        const val KEY_CLUSTER_MEMBERSHIP_VERSION = "cluster_membership_version"
        const val KEY_MEMBERSHIP_PROTOCOL_SINCE = "membership_protocol_since_epoch_ms"
        const val KEY_LAN_SCAN_BACKOFF = "lan_scan_backoff"
        const val KEY_DESKTOP_LAYOUT = "desktop_layout_mode"
        const val KEY_DESKTOP_NAV_POSITION = "desktop_nav_position"
        const val KEY_DESKTOP_SPLIT_FRACTION = "desktop_split_fraction"
        const val KEY_EXPLORER_SPLIT_FRACTION = "explorer_split_fraction"
        const val KEY_EXPLORER_FAVORITES = "explorer_favorites"
        const val KEY_APP_CACHE_EXCLUSIONS = "app_cache_exclusions"
        const val KEY_EXTERNAL_FOLDERS = "external_folders"
        const val KEY_UPDATE_CHECK_PROMPT_SHOWN = "update_check_prompt_shown"
        const val KEY_POST_PAIR_SETUP_DISMISSED = "post_pair_setup_dismissed"
        const val KEY_BACKUP_CONFIG = "backup_config"
        const val KEY_EXPLORER_SPLIT_ENABLED = "explorer_split_enabled"
        const val KEY_DESKTOP_UI_STYLE = "desktop_ui_style"
        const val KEY_EXPLORER_VIEW_MODE = "explorer_view_mode"
        const val KEY_EXPLORER_SORT = "explorer_sort"
        const val KEY_EXPLORER_SHOW_HIDDEN = "explorer_show_hidden"
        const val KEY_EXPLORER_GRID_SIZE = "explorer_grid_size"
        const val KEY_DEVICES_VIEW_MODE = "devices_view_mode"
        const val KEY_DEVICE_DETAILS_DISPLAY = "device_details_display"
        const val KEY_DEVICE_DETAILS_ALLOW_CELLULAR = "device_details_allow_cellular"
        const val KEY_CELLULAR_ENABLED = "cellular_enabled"
        const val KEY_GOOGLE_DRIVE_RELAY = "google_drive_relay_enabled"
        const val KEY_DRIVE_RELAY_MAX_MB = "drive_relay_max_mb"
        const val KEY_DRIVE_RELAY_OPT_IN_PROMPT_SHOWN = "drive_relay_opt_in_prompt_shown"
        const val KEY_DRIVE_PURGE_AFTER_72H = "drive_purge_after_72h"
        const val KEY_DRIVE_RELAY_ENCRYPTION = "drive_relay_encryption"
        const val KEY_DRIVE_RELAY_UPLOAD_JOBS = "drive_relay_upload_jobs"
        const val KEY_CELLULAR_SEND_PROMPT_ACK = "cellular_send_prompt_ack"
        const val KEY_CELLULAR_RECEIVE_PROMPT_ACK = "cellular_receive_prompt_ack"
        const val KEY_DIAGNOSTICS_PRIVATE_KEY = "diagnostics_private_key_b64"
        const val KEY_KINETIC_NODE_OFFSETS = "kinetic_node_offsets"
        const val KEY_TAILSCALE_SETUP_EXPANDED = "tailscale_setup_expanded"
        const val KEY_TAILSCALE_ENABLED = "tailscale_enabled"
        const val KEY_IROH_ENABLED = "iroh_enabled"
        const val KEY_IROH_ADVANCED_DEBUG = "iroh_advanced_debug"
        const val KEY_IROH_REST_WHEN_IDLE = "iroh_rest_when_idle"
        const val KEY_IROH_RELAY_TOKEN = "iroh_relay_token"
        const val KEY_IROH_SECRET_KEY = "iroh_secret_key_b64"
        const val KEY_FRIENDS_SECRET_KEY = "friends_secret_key_b64"
        const val KEY_DB_FIELD_KEY = "db_field_key_b64"
        const val KEY_CLUSTER_RECORD_KEY = "cluster_record_key_json"
        const val KEY_KICK_HANDLED_VERSION = "kick_handled_version"
        const val KEY_FRIENDS_HIDE_IP = "friends_hide_ip"
        const val KEY_GUEST_LINK_CONSENT = "guest_link_consent"
        const val KEY_REMOVE_PHOTO_DATA = "remove_photo_data"
        const val KEY_FRIENDS_MAX_FILE_MB = "friends_max_file_mb"
        const val KEY_FRIENDS_PINNED = "friends_pinned_keys"
        const val KEY_FRIENDS_INTRO_SEEN = "friends_intro_seen"
        const val KEY_IROH_PEERS = "iroh_peers_json"
        const val KEY_TAILSCALE_AUTH_KEY = "tailscale_auth_key"
        const val KEY_TAILSCALE_AUTH_KEY_FINGERPRINT = "tailscale_auth_key_fingerprint"
        const val KEY_SHOW_ADVANCED_SETTINGS = "show_advanced_settings"
    }
}
