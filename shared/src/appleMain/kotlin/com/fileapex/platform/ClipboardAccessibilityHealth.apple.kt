package com.fileapex.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

actual object ClipboardAccessibilityHealth {
    private val reenable = MutableStateFlow(false)
    actual val needsReenable: StateFlow<Boolean> get() = reenable.asStateFlow()

    actual fun start() {}

    actual fun onBound() {}

    actual fun onUnbound() {}

    actual fun refresh() {}

    actual fun dismissPrompt() {}

    actual fun openFix() {}

    actual fun isBound(): Boolean = false

    actual fun isListed(): Boolean = false
}
