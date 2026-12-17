package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Test

/** "Show in Finder / Explorer / Files" selects the item where the system file manager allows it. */
class DesktopRevealTest {
    @Test fun eachSystemGetsItsOwnCommand() {
        assertEquals(listOf("open", "-R", "/Users/a/b.txt"), DesktopReveal.command(DesktopPlatformPaths.DesktopOs.MacOs, "/Users/a/b.txt"))
        assertEquals(listOf("explorer.exe", "/select,C:\\a\\b.txt"), DesktopReveal.command(DesktopPlatformPaths.DesktopOs.Windows, "C:\\a\\b.txt"))
        assertEquals(listOf("xdg-open", "/home/a"), DesktopReveal.command(DesktopPlatformPaths.DesktopOs.Linux, "/home/a/b.txt"))
    }
}
