package com.fileapex.platform

import com.sun.jna.Library
import com.sun.jna.Native

/**
 * A window opened inside the background service has to appear on the screen of the person who asked for it. The service may
 * have started before the desktop session existed, so the launcher sends its display variables with the request and the
 * service applies them before AWT starts.
 */
object DesktopDisplayEnv {
    private val names = listOf("DISPLAY", "WAYLAND_DISPLAY", "XAUTHORITY", "XDG_RUNTIME_DIR", NO_WINDOW_FRAMES)
    private const val MAX_VALUE = 512

    /** KDE sets this for its session: it does not wrap X11 windows, and AWT ignores resizes of an unwrapped window unless told so. */
    private const val NO_WINDOW_FRAMES = "_JAVA_AWT_WM_NONREPARENTING"

    fun capture(read: (String) -> String?): Map<String, String> =
        names.mapNotNull { name -> read(name)?.takeIf(::sane)?.let { name to it } }.toMap()

    fun apply(requested: Map<String, String>, current: (String) -> String?, set: (String, String) -> Unit) {
        names.forEach { name ->
            val value = requested[name]?.takeIf(::sane) ?: return@forEach
            if (current(name) != value) set(name, value)
        }
    }

    fun available(read: (String) -> String?): Boolean = !read("DISPLAY").isNullOrBlank() || !read("WAYLAND_DISPLAY").isNullOrBlank()

    /** A macOS login session always has a window server; only the other desktops name theirs in the environment. */
    fun sessionHasDisplay(read: (String) -> String?, os: DesktopPlatformPaths.DesktopOs = DesktopPlatformPaths.desktopOs): Boolean =
        os == DesktopPlatformPaths.DesktopOs.MacOs || available(read)

    private fun sane(value: String): Boolean = value.isNotBlank() && value.length <= MAX_VALUE && value.none { it == '\n' || it == '\r' || it == '\u0000' }

    @Volatile private var displayReady = sessionHasDisplay(System::getenv)
    @Volatile private var forcedClosed = false

    /** False in a background service that has no display yet: touching AWT then breaks it for the rest of the process. */
    fun awtUsable(): Boolean = !forcedClosed && usable(serviceRunning = DesktopHeadless.active != null, displayReady = displayReady)

    internal fun usable(serviceRunning: Boolean, displayReady: Boolean): Boolean = !serviceRunning || displayReady

    fun markDisplayReady() {
        displayReady = true
    }

    internal fun closeForTest(): AutoCloseable {
        forcedClosed = true
        return AutoCloseable { forcedClosed = false }
    }

    private interface LibC : Library {
        fun setenv(name: String, value: String, overwrite: Int): Int
    }

    private val libc: LibC by lazy { Native.load("c", LibC::class.java) }

    /** The real environment the AWT toolkit reads; `System.getenv` is a snapshot and cannot be changed. */
    fun setProcessEnv(name: String, value: String) {
        check(libc.setenv(name, value, 1) == 0) { "setenv failed" }
    }
}
