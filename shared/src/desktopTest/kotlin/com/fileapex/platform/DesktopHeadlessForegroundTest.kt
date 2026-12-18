package com.fileapex.platform

import com.fileapex.domain.presence.PresenceForegroundRefresh
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopHeadlessForegroundTest {
    private val source = File("src/desktopMain/kotlin/com/fileapex/platform/DesktopHeadless.kt").readText()

    @Test
    fun aWindowlessServiceNeverReportsItselfAsInForeground() {
        assertFalse(source.contains("onAppForegrounded"))
        PresenceForegroundRefresh.onServiceStarted()
        assertFalse(PresenceForegroundRefresh.isForeground.value)
    }

    @Test
    fun theLaunchCoordinatorsStartAfterPresenceAndBeforeTheServiceParks() {
        val steps = mutableListOf<String>()
        val service = DesktopHeadless(
            awaitServices = { steps += "services" },
            startShareServer = { steps += "server" },
            startPresence = { steps += "presence" },
            startCliIpc = { steps += "ipc" },
            startLaunchWork = { steps += "launch" },
            shutdown = { steps += "shutdown" }
        )
        val done = CountDownLatch(1)
        Thread { service.run(); done.countDown() }.apply { isDaemon = true; start() }
        while ("launch" !in steps) Thread.sleep(10)
        service.requestStop()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("services", "server", "presence", "ipc", "launch", "shutdown"), steps)
    }
}
