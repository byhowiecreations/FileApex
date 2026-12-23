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
        val slug = os.trim().ifBlank { platform.trim() }.lowercase()
        return if (slug.startsWith("ios") || slug.startsWith("ipados")) PlatformFeatures.sandboxRootLabel("iOS") else null
    }

    /** Only Android lets an app read other apps' notifications; iOS and computers can only receive them. */
    fun canShareNotifications(os: String, platform: String = ""): Boolean = isAndroid(os, platform)
}
