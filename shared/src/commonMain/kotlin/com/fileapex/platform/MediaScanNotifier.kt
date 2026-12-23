package com.fileapex.platform

/**
 * Notifies the OS media index when a local file is created, copied, moved, or renamed
 * so gallery apps see changes written directly to shared storage.
 */
object MediaScanHooks {
    internal var testListener: ((String) -> Unit)? = null

    fun notifyWritten(absolutePath: String) {
        if (absolutePath.isBlank()) return
        testListener?.invoke(absolutePath)
        scanLocalMediaFile(absolutePath)
    }
}

internal expect fun scanLocalMediaFile(absolutePath: String)
