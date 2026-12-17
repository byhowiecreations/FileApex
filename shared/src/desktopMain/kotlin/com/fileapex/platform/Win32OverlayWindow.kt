package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.awt.Window

/**
 * Turns a transparent Windows JWindow into a click-through, non-activating topmost overlay so
 * arrivals render smoothly over the desktop without catching clicks or flickering.
 */
internal object Win32OverlayWindow {
    private const val GWL_EXSTYLE = -20
    private const val WS_EX_TRANSPARENT = 0x00000020
    private const val WS_EX_LAYERED = 0x00080000
    private const val WS_EX_NOACTIVATE = 0x08000000
    private const val WS_EX_TOPMOST = 0x00000008

    private val user32: NativeLibrary by lazy { NativeLibrary.getInstance("user32") }

    fun makeClickThrough(window: Window): Boolean {
        if (!DesktopPlatformPaths.isWindows()) return false
        return cancellableCatching("Win32OverlayWindow makeClickThrough") {
            val hwnd: Pointer = Native.getWindowPointer(window) ?: return@cancellableCatching false
            val getLong = user32.getFunction("GetWindowLongW")
            val setLong = user32.getFunction("SetWindowLongW")
            val exStyle = getLong.invokeInt(arrayOf(hwnd, GWL_EXSTYLE))
            val updated = exStyle or WS_EX_LAYERED or WS_EX_TRANSPARENT or WS_EX_NOACTIVATE or WS_EX_TOPMOST
            setLong.invokeInt(arrayOf(hwnd, GWL_EXSTYLE, updated))
            true
        }.getOrDefault(false)
    }
}
