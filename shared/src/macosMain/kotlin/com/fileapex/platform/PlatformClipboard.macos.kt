package com.fileapex.platform

actual object PlatformClipboard {
    actual fun getSystemClipboardText(): String? = null

    actual fun getSystemClipboardImageBytes(): ByteArray? = null

    actual fun getSystemClipboardTimestamp(): Long? = null

    actual fun isSystemClipboardSensitive(): Boolean = false

    actual fun setSystemClipboardText(text: String) {}

    actual fun applyRemoteText(text: String, sourceDeviceName: String) {}

    actual fun applyRemoteImage(bytes: ByteArray, mimeType: String, sourceDeviceName: String) {}

    actual fun openUrlInDefaultBrowser(url: String) {}

    actual fun sharePlainText(text: String, title: String) {}
}
