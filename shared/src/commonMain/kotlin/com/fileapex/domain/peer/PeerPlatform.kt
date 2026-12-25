package com.fileapex.domain.peer

import com.fileapex.platform.PlatformFeatures

/**
 * OS / platform classification for transfer routing (LAN vs Drive vs FCM).
 */
object PeerPlatform {
    fun isDesktop(os: String, platform: String = ""): Boolean {
        val slug = os.trim().ifBlank { platform.trim() }.lowercase()
        return slug == "macos" ||
            slug == "windows" ||
            slug == "linux" ||
            slug == "desktop" ||
            slug.startsWith("mac") ||
            slug.startsWith("win")
    }

    fun isAndroid(os: String, platform: String = ""): Boolean {
        if (isDesktop(os, platform)) return false
        val slug = os.trim().ifBlank { platform.trim() }.lowercase()
        return slug.isEmpty() || slug == "android"
    }

    /** The name of a sandboxed peer's top folder: an iPhone or iPad reports a container path that means nothing to its owner. */
    fun sandboxRootLabel(os: String, platform: String = ""): String? {
        return if (isIphoneOrIpad(os, platform)) PlatformFeatures.sandboxRootLabel("iOS") else null
    }

    fun isIphoneOrIpad(os: String, platform: String = ""): Boolean {
        val slug = os.trim().ifBlank { platform.trim() }.lowercase()
        return slug.startsWith("ios") || slug.startsWith("ipados")
    }

    /** Only Android lets an app read other apps' notifications; iOS and computers can only receive them. */
    fun canShareNotifications(os: String, platform: String = ""): Boolean = isAndroid(os, platform)

    /** iOS keeps accepting connections for an app it has put to sleep, so a connection says nothing; only an answer does. */
    fun mustAnswerBeforeSending(os: String, platform: String = ""): Boolean = isIphoneOrIpad(os, platform)

    /** The iPhone app has no Google Drive, so a file sent there for it would never arrive. */
    fun receivesThroughDrive(os: String, platform: String = ""): Boolean = !isIphoneOrIpad(os, platform)
}
