package com.fileapex.platform

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fileapex.util.TimeUtils
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The share server lives in this process, so only a sign of life from this process may stop the watchdog from starting it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareServerWatchdogRestartTest {
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        com.fileapex.data.settings.initAndroidAppSettings(app)
        ServiceWatchdogScheduler.clearShareServerHeartbeat()
    }

    @After
    fun tearDown() = ServiceWatchdogScheduler.clearShareServerHeartbeat()

    /** What 0.24.4 and earlier left on disk when the process was killed. */
    private fun heartbeatSavedByAKilledProcess() {
        app.createDeviceProtectedStorageContext()
            .getSharedPreferences("fileapex_watchdog_direct_boot", Context.MODE_PRIVATE)
            .edit().putLong("share_server_heartbeat_epoch_ms", TimeUtils.now()).commit()
    }

    private fun startedService(): String? = shadowOf(app).nextStartedService?.component?.className

    private fun alarm() = ShareServerRestartCoordinator.attemptWatchdogRestart(
        app, ShareServerRestartCoordinator.RestartTrigger.WATCHDOG_ALARM
    )

    @Test
    fun theAlarmStartsTheServiceWhenOnlyAKilledProcessWasAlive() {
        heartbeatSavedByAKilledProcess()
        assertFalse(ServiceWatchdogScheduler.isShareServerRunning())
        alarm()
        assertEquals("com.fileapex.network.FileShareServerService", startedService())
    }

    @Test
    fun theAlarmLeavesARunningServiceAlone() {
        ServiceWatchdogScheduler.recordShareServerHeartbeat()
        assertTrue(ServiceWatchdogScheduler.isShareServerRunning())
        alarm()
        assertNull(startedService())
    }

    @Test
    fun theAlarmStartsTheServiceAfterItStopped() {
        ServiceWatchdogScheduler.recordShareServerHeartbeat()
        ServiceWatchdogScheduler.clearShareServerHeartbeat()
        alarm()
        assertEquals("com.fileapex.network.FileShareServerService", startedService())
    }

    @Test
    fun theServiceEndsItsHeartbeatOnEveryStopBeforeItAsksForARestart() {
        val path = "composeApp/src/androidMain/kotlin/com/fileapex/network/FileShareServerService.kt"
        val text = (File(path).takeIf { it.exists() } ?: File("..").resolve(path)).readText()
        val onDestroy = text.substringAfter("override fun onDestroy()").substringBefore("override fun onBind")
        val clear = onDestroy.indexOf("clearShareServerHeartbeat()")
        assertTrue("the heartbeat outlives the service", clear in 0 until onDestroy.indexOf("when {"))
    }
}
