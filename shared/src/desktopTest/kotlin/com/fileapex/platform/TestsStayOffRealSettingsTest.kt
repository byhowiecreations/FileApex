package com.fileapex.platform

import java.io.File
import java.util.prefs.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests run on the machine the owner uses. A wipe test once cleared the Bulletin Board cursors of the installed app
 * (2026-12-22), because Preferences and the home folder were the real ones.
 */
class TestsStayOffRealSettingsTest {
    @Test
    fun preferencesLiveInMemory() =
        assertEquals("com.fileapex.testsupport.MemoryPreferencesFactory\$Node", Preferences.userRoot().javaClass.name)

    @Test
    fun theHomeFolderIsATemporaryOne() {
        val home = File(System.getProperty("user.home")).canonicalPath
        assertTrue(home, home.contains("${File.separator}build${File.separator}"))
        System.getenv("HOME")?.let { assertNotEquals(File(it).canonicalPath, home) }
        assertTrue(DesktopPlatformPaths.applicationSupportDirectory().canonicalPath.startsWith(home) || System.getenv("LOCALAPPDATA") != null || System.getenv("XDG_DATA_HOME") != null)
    }
}
