package com.fileapex.platform

import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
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
        System.setProperty("user.home", previousHome ?: "")
    }

    @Test
    fun aWindowlessCrashWritesNoDesktopFile() {
        DesktopCrashHandler.windowless = true

        DesktopCrashHandler.handleCrash(Thread.currentThread(), IllegalStateException("boom"))

        assertFalse(File(DesktopPlatformPaths.userDesktopDirectory(), "FileApex-error.log").exists())
    }
}
