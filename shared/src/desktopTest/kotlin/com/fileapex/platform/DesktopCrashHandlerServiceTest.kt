package com.fileapex.platform

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A background service has no one to read a Desktop file or a dialog; a crash goes to the log the service already keeps. */
class DesktopCrashHandlerServiceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var previousHome: String? = null

    @Before
    fun isolateHome() {
        previousHome = System.getProperty("user.home")
        System.setProperty("user.home", temp.newFolder().absolutePath)
    }

    @After
    fun restore() {
        DesktopCrashHandler.windowless = false
        DesktopCrashHandler.startupComplete = false
        DesktopCrashHandler.showDialog = DesktopCrashHandler.defaultDialog
        System.setProperty("user.home", previousHome ?: "")
    }

    @Test
    fun aWindowlessCrashWritesNoDesktopFile() {
        DesktopCrashHandler.windowless = true

        DesktopCrashHandler.handleCrash(Thread.currentThread(), IllegalStateException("boom"))

        assertFalse(File(DesktopPlatformPaths.userDesktopDirectory(), "FileApex-error.log").exists())
    }

    @Test
    fun aCrashAfterStartupNeverBlocksTheCallingThreadWithADialog() {
        val shown = mutableListOf<String>()
        DesktopCrashHandler.showDialog = { _, title -> shown += title }
        DesktopCrashHandler.startupComplete = true

        DesktopCrashHandler.handleCrash(Thread.currentThread(), IllegalStateException("drop failed"))

        assertTrue(shown.isEmpty())
        assertTrue(File(DesktopPlatformPaths.userDesktopDirectory(), "FileApex-error.log").readText().contains("drop failed"))
    }

    @Test
    fun aLaterCrashIsAddedToTheSameFileAndNeverReplacesTheFirst() {
        DesktopCrashHandler.showDialog = { _, _ -> }
        DesktopCrashHandler.startupComplete = true

        DesktopCrashHandler.handleCrash(Thread.currentThread(), IllegalStateException("first cause"))
        DesktopCrashHandler.handleCrash(Thread.currentThread(), IllegalStateException("second cause"))

        val text = File(DesktopPlatformPaths.userDesktopDirectory(), "FileApex-error.log").readText()
        assertTrue(text.contains("first cause") && text.contains("second cause"))
        assertTrue(text.indexOf("first cause") < text.indexOf("second cause"))
    }

    @Test
    fun theLogStartsFreshOnceItIsTooBigToKeepAppending() {
        DesktopCrashHandler.showDialog = { _, _ -> }
        val file = File(DesktopPlatformPaths.userDesktopDirectory(), "FileApex-error.log")
        file.writeText("x".repeat(2_000_000))

        DesktopCrashHandler.handleCrash(Thread.currentThread(), IllegalStateException("fresh start"))

        assertTrue(file.length() < 1_000_000)
        assertTrue(file.readText().contains("fresh start"))
    }

    @Test
    fun aCrashBeforeTheWindowIsUpStillShowsTheStartupDialog() {
        val shown = mutableListOf<String>()
        DesktopCrashHandler.showDialog = { _, title -> shown += title }

        DesktopCrashHandler.handleCrash(Thread.currentThread(), IllegalStateException("early"))

        assertEquals(1, shown.size)
    }
}
