package com.fileapex.platform

/** The accessibility, battery-whitelist and Shizuku rows are Android-only; there is nothing to report on Apple. */
actual object ClipboardRuntimeDiagnostics {
    actual fun snapshot(): ClipboardRuntimeSnapshot = ClipboardRuntimeSnapshot(
        accessibilityBound = false,
        accessibilityListed = false,
        batteryWhitelisted = true,
        notificationsEnabled = false,
        restrictedSettingsRelevant = false,
        restrictedSettingsBlocked = false,
        shizukuActive = false,
        shizukuInstalled = false,
        shizukuRunning = false
    )

    actual fun requestShizukuPermission() {}

    actual fun openShizuku() {}

    actual fun activateShizuku() {}

    actual fun openNotificationSettings() {}
}
