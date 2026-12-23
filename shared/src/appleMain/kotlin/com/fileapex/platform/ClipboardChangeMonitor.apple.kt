package com.fileapex.platform

actual object ClipboardChangeMonitor {
    actual fun start(onTextChanged: (String) -> Unit) {}

    actual fun stop() {}

    actual fun onAppForegrounded() {}

    actual fun onAppBackgrounded() {}

    actual fun onWindowFocusChanged(hasFocus: Boolean) {}

    actual fun hasWindowFocus(): Boolean = false

    actual fun onShizukuOptInChanged() {}
}
