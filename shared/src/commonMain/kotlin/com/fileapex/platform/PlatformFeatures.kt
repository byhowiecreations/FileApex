package com.fileapex.platform

/** What this device's app can offer, decided from the platform label, so settings rows never promise what the platform cannot do. */
object PlatformFeatures {
    private const val IPHONE = "iOS"
    private const val ANDROID = "Android"

    /** The iPhone saves received files in its one app folder, which cannot be moved. */
    fun choosesReceiveFolder(platformLabel: String): Boolean = platformLabel != IPHONE

    /** The iPhone page holds its shared locations and Photos options, not drives. */
    fun sharedDrivesTitleKey(platformLabel: String): String = when (platformLabel) {
        IPHONE -> "shared_iphone_locations"
        ANDROID -> "receive_folder"
        else -> "shared_drives"
    }

    /** Android's page is about its receive folder only; paired devices already browse its whole shared storage. */
    fun offersSharingOtherDrives(platformLabel: String): Boolean = platformLabel != ANDROID

    /** Received photos and videos can go to DCIM/FileApex, where gallery apps look first. */
    fun savesReceivedMediaToDcim(platformLabel: String): Boolean = platformLabel == ANDROID

    /** Its shared folders are the ones its owner added from the Files app; there are no other drives. */
    fun sharedDrivesSwitchKey(platformLabel: String): String = if (platformLabel == IPHONE) "shared_iphone_locations_switch" else "shared_drives_switch"

    fun sharedDrivesDescKey(platformLabel: String): String = if (platformLabel == IPHONE) "shared_iphone_locations_desc" else "shared_drives_desc"

    /** The name for a settings title, from the hardware identifier such as `iPad14,8`. */
    fun appleDeviceName(hardwareModel: String): String = if (hardwareModel.startsWith("iPad")) "iPad" else "iPhone"

    /** The iPhone has no drag, flick or top edge gesture yet. */
    fun dragGestures(platformLabel: String): Boolean = platformLabel != IPHONE

    /** An arriving file is animated by the desktop overlay and by Android; the iPhone app has no such animation. */
    fun animatesArrivals(platformLabel: String): Boolean = platformLabel != IPHONE

    /** The desktop home page takes files dragged in from other apps, so only it invites them. */
    fun homeTakesDroppedFiles(platformLabel: String): Boolean = platformLabel != "Android" && platformLabel != IPHONE

    /** iOS stops an app that is not in front, so a clipboard watcher that sends by itself cannot run. */
    fun watchesClipboardAutomatically(platformLabel: String): Boolean = platformLabel != IPHONE

    /** The iPhone exposes no graphics information. */
    fun reportsGraphics(platformLabel: String): Boolean = platformLabel != IPHONE

    /** An iPhone app is closed from the app switcher; Apple does not allow one to quit itself. */
    fun quitsFromSettings(platformLabel: String): Boolean = platformLabel != IPHONE

    /** Tailscale, Iroh and the Google features are not part of the iPhone app or the F-Droid build. */
    fun remoteAccess(platformLabel: String, fdroidBuild: Boolean): Boolean = platformLabel != IPHONE && !fdroidBuild

    /** Without remote access the text leaves Tailscale, Iroh, the Drive relay and the Google backup out. */
    fun advancedSettingsTextKey(platformLabel: String, fdroidBuild: Boolean = false): String =
        if (remoteAccess(platformLabel, fdroidBuild)) "settings_show_advanced_desc" else "settings_show_advanced_desc_ios"

    /** Only a build that updates itself checks GitHub, so only its setup card says so. */
    fun setupCardTextKey(updatedByStore: Boolean): String = if (updatedByStore) "post_pair_setup_body_store" else "post_pair_setup_body"

    /** On the iPhone the switch also decides whether a transfer goes on after the owner leaves the app. */
    fun liveActivityTextKey(platformLabel: String): String = if (platformLabel == IPHONE) "live_activity_desc_ios" else "live_activity_desc"

    /** Apple's rules keep an iPhone's storage and running time from other devices. */
    fun reportsStorageAndUptime(platformLabel: String): Boolean = platformLabel != IPHONE

    /** The iPhone app sees only its own container, so there are no storage places to choose between. */
    fun managesLocalPlaces(platformLabel: String): Boolean = platformLabel != IPHONE

    /** The iPhone app has one folder of its own and Photos cannot be changed, so there is nowhere to move a file to. */
    fun movesLocalFiles(platformLabel: String): Boolean = platformLabel != IPHONE

    /** The iPhone names every announcement by device id, so an id outside the roster is another cluster and is left alone. */
    fun probesUnknownBonjourIds(platformLabel: String): Boolean = platformLabel != IPHONE

    /** The Photos library exists only on the iPhone, so only its settings page offers saving received media there. */
    fun savesReceivedMediaToPhotos(platformLabel: String): Boolean = platformLabel == IPHONE

    /** An Android device and a computer may send the clipboard through Google when the phone has no direct route. */
    fun sendsClipboardThroughGoogle(platformLabel: String): Boolean = platformLabel != IPHONE

    /** Only Android gets Google pushes, so only it can receive a clipboard text or a confirmation that way. */
    fun receivesGooglePushes(platformLabel: String): Boolean = platformLabel == ANDROID

    /** The iPhone's storage root is its container, so the menu names it as the folder the Files app shows. */
    fun sandboxRootLabel(platformLabel: String): String? = if (platformLabel == IPHONE) "FileApex" else null

    /** Title and text shown while the system's own settings hold back every notification. */
    fun notificationsOffTextKeys(platformLabel: String): Pair<String, String> =
        if (platformLabel == IPHONE) "iphone_notifications_off_title" to "iphone_notifications_off_desc"
        else "system_notifications_off_title" to "system_notifications_off_desc"
}
