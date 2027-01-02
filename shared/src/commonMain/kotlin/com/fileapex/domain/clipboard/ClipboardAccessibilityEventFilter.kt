package com.fileapex.domain.clipboard

/**
 * Single owner deciding whether an Android accessibility event should be ignored for clipboard capture
 * (active IME windows, default IME package, and game apps) so typing and gaming never cause false triggers
 * or unnecessary event processing.
 */
object ClipboardAccessibilityEventFilter {
    fun extractImePackage(defaultInputMethod: String?): String? =
        defaultInputMethod?.substringBefore('/')?.trim()?.takeIf { it.isNotEmpty() }

    fun shouldIgnore(
        isImeWindow: Boolean,
        eventPackage: String?,
        defaultInputMethod: String?,
        isGameApp: Boolean
    ): Boolean {
        if (isImeWindow || isGameApp) return true
        val pkg = eventPackage?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        val imePkg = extractImePackage(defaultInputMethod)
        return imePkg != null && pkg == imePkg
    }
}
