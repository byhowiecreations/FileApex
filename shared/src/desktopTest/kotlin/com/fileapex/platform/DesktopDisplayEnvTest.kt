package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The window opens inside the service, so it needs the display of whoever asked for it, not what the service started with. */
class DesktopDisplayEnvTest {
    /** KDE does not wrap X11 windows; without its hint Java ignores every resize of the window the service opens. */
    @Test
    fun theWindowManagerHintForJavaGoesAlongWithTheDisplay() {
        val desktop = mapOf("DISPLAY" to ":0", "_JAVA_AWT_WM_NONREPARENTING" to "1")
        val set = mutableMapOf<String, String>()
        DesktopDisplayEnv.apply(DesktopDisplayEnv.capture(desktop::get), current = { null }) { name, value -> set[name] = value }
        assertEquals(desktop, set)
    }

    @Test
    fun captureKeepsOnlyTheDisplayVariablesWithSaneValues() {
        val env = mapOf(
            "DISPLAY" to ":0", "WAYLAND_DISPLAY" to "wayland-0", "XAUTHORITY" to "/run/user/1000/.mutter-Xwaylandauth.ABC", "XDG_RUNTIME_DIR" to "/run/user/1000",
            "HOME" to "/home/a", "PATH" to "/usr/bin", "LD_PRELOAD" to "/x.so"
        )

        assertEquals(setOf("DISPLAY", "WAYLAND_DISPLAY", "XAUTHORITY", "XDG_RUNTIME_DIR"), DesktopDisplayEnv.capture { env[it] }.keys)
    }

    @Test
    fun captureDropsBlankOversizedAndMultilineValues() {
        val env = mapOf("DISPLAY" to "  ", "WAYLAND_DISPLAY" to "a\nb", "XAUTHORITY" to "x".repeat(600), "XDG_RUNTIME_DIR" to "/run/user/1000")

        assertEquals(mapOf("XDG_RUNTIME_DIR" to "/run/user/1000"), DesktopDisplayEnv.capture { env[it] })
    }

    @Test
    fun applySetsOnlyKnownVariablesThatDiffer() {
        val set = mutableMapOf<String, String>()
        val current = mapOf("DISPLAY" to ":0", "XDG_RUNTIME_DIR" to "/run/user/1000")

        DesktopDisplayEnv.apply(
            mapOf("DISPLAY" to ":0", "WAYLAND_DISPLAY" to "wayland-1", "LD_PRELOAD" to "/x.so", "XDG_RUNTIME_DIR" to "/run/user/1001"),
            { current[it] }
        ) { key, value -> set[key] = value }

        assertEquals(mapOf("WAYLAND_DISPLAY" to "wayland-1", "XDG_RUNTIME_DIR" to "/run/user/1001"), set)
    }

    @Test
    fun aDisplayMeansDisplayOrWaylandDisplayIsSet() {
        assertTrue(DesktopDisplayEnv.available(mapOf("DISPLAY" to ":1")::get))
        assertTrue(DesktopDisplayEnv.available(mapOf("WAYLAND_DISPLAY" to "wayland-0")::get))
        assertFalse(DesktopDisplayEnv.available(mapOf("DISPLAY" to "", "HOME" to "/h")::get))
        assertFalse(DesktopDisplayEnv.available { null })
    }
}

/** AWT started without a display fails for good in that process, so a service with no window must not touch it at all. */
class DesktopAwtGateTest {
    @Test
    fun awtIsUsableInTheWindowAppAndInAServiceOnlyOnceADisplayIsReady() {
        assertTrue(DesktopDisplayEnv.usable(serviceRunning = false, displayReady = false))
        assertFalse(DesktopDisplayEnv.usable(serviceRunning = true, displayReady = false))
        assertTrue(DesktopDisplayEnv.usable(serviceRunning = true, displayReady = true))
    }

    @Test
    fun withTheGateClosedTheClipboardAndTheMonitorLeaveAwtAlone() {
        DesktopDisplayEnv.closeForTest().use {
            assertFalse(DesktopDisplayEnv.awtUsable())
            assertEquals(null, PlatformClipboard.getSystemClipboardText())
            assertEquals(null, PlatformClipboard.getSystemClipboardImageBytes())
            PlatformClipboard.setSystemClipboardText("must not be written")
            ClipboardChangeMonitor.start { }
            ClipboardChangeMonitor.stop()
        }
        assertTrue(DesktopDisplayEnv.awtUsable())
    }

    @Test
    fun aMacLoginSessionAlwaysHasADisplayWithoutAnyVariable() {
        assertTrue(DesktopDisplayEnv.sessionHasDisplay({ null }, DesktopPlatformPaths.DesktopOs.MacOs))
        assertFalse(DesktopDisplayEnv.sessionHasDisplay({ null }, DesktopPlatformPaths.DesktopOs.Linux))
    }
}
