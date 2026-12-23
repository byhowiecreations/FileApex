package com.fileapex.platform

actual object BootLaunchPreference {
    actual fun onPreferenceChanged(enabled: Boolean) {}

    actual fun syncFromSettings() {}

    actual fun usesDesktopAutostart(): Boolean = false
}
