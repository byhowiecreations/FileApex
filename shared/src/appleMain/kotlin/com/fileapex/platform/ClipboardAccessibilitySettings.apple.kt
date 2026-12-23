package com.fileapex.platform

actual object ClipboardAccessibilitySettings {
    actual fun openSystemPrompt() {}

    actual fun openAppInfo() {}

    actual fun isServiceEnabled(): Boolean = false

    actual fun isRestrictedSettingsBlocked(): Boolean = false
}
