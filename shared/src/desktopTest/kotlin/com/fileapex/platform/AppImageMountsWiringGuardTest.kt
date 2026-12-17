package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sweep runs at every start and the service lets go of its own mount as its last step, or an AppImage leaves a dead mount behind each stop. */
class AppImageMountsWiringGuardTest {
    private fun source(path: String) = File("src/desktopMain/kotlin/com/fileapex/platform/$path").readText()

    @Test fun everyDesktopStartSweepsDeadMounts() = assertTrue(source("DesktopBootstrap.kt").contains("AppImageMounts.sweepAtStart()"))

    @Test fun theServiceDetachesItsOwnMountAfterItsServicesStopped() {
        val stop = source("DesktopHeadless.kt").substringAfter("fun stopServices()")
        assertTrue(stop.indexOf("CliIpcDaemon.stop()") in 0 until stop.indexOf("AppImageMounts.detachOwnAtExit()"))
    }
}
