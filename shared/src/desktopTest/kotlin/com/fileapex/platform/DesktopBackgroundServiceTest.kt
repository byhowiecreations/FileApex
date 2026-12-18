package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The Settings switch for the background service: what it changes now, what waits for the next start, and the restart it offers. */
class DesktopBackgroundServiceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val calls = mutableListOf<List<String>>()
    private val spawned = mutableListOf<List<String>>()
    private var quits = 0

    private fun service(windowOwner: Boolean, launcher: String? = "/opt/fileapex/bin/FileApex") = DesktopBackgroundService(
        installer = DesktopServiceInstaller(temp.newFolder(), temp.newFolder(), launcher, { true }) { calls += it; 0 },
        runsAsService = { !windowOwner },
        pid = { 4242L },
        spawn = { spawned += it; true },
        quit = { quits++ }
    )

    @Test
    fun turningOnFromAWindowAppOnlyWritesTheUnitAndAsksForARestart() {
        val svc = service(windowOwner = true)
        assertFalse(svc.isOn())
        assertEquals(BackgroundServiceChange.NeedsRestart, svc.setOn(true))
        assertTrue(svc.isOn())
        assertTrue(calls.none { "--now" in it })
        assertTrue(spawned.isEmpty() && quits == 0)
    }

    @Test
    fun turningOffFromTheServiceLeavesItRunningUntilItIsStopped() {
        val svc = service(windowOwner = false)
        svc.setOn(true)
        calls.clear()
        assertEquals(BackgroundServiceChange.Applied, svc.setOn(false))
        assertFalse(svc.isOn())
        assertTrue(calls.none { it.contains("--now") })
    }

    @Test
    fun aLauncherThatIsUnknownRefusesTheSwitch() {
        val svc = service(windowOwner = true, launcher = null)
        assertTrue(svc.setOn(true) is BackgroundServiceChange.Failed)
        assertFalse(svc.isOn())
    }

    @Test
    fun restartNowWaitsForThisProcessToExitThenStartsTheUnitAndOpensTheWindow() {
        val svc = service(windowOwner = true)
        svc.setOn(true)
        assertTrue(svc.restartNow())
        val script = spawned.single()
        assertEquals(listOf("/bin/sh", "-c"), script.take(2))
        assertTrue(script[2].contains("kill -0 4242"))
        assertTrue(script[2].startsWith("unset LD_LIBRARY_PATH APPDIR ARGV0 OWD; "))
        assertTrue(script[2].indexOf("kill -0") < script[2].indexOf("systemctl --user start fileapex.service"))
        assertTrue(script[2].indexOf("systemctl --user start") < script[2].indexOf("exec \"\$0\""))
        assertFalse("systemctl returns once the unit reports ready, so no polling loop is needed", script[2].contains("until") || script[2].contains("sleep 0.5"))
        assertTrue(script[2].contains("exec \"\$0\""))
        assertEquals("/opt/fileapex/bin/FileApex", script[3])
        assertEquals(1, quits)
    }

    @Test
    fun restartNowDoesNotQuitWhenTheHelperCannotBeStarted() {
        val svc = DesktopBackgroundService(
            DesktopServiceInstaller(temp.newFolder(), temp.newFolder(), "/x/FileApex", { true }) { 0 },
            runsAsService = { false }, pid = { 1L }, spawn = { false }, quit = { quits++ }
        )
        assertFalse(svc.restartNow())
        assertEquals(0, quits)
    }

    @Test
    fun theSourceOfTheWaitingScriptNeverTakesTheLauncherFromTheShellText() {
        val svc = service(windowOwner = true, launcher = "/home/o'brien/\$(x)/FileApex")
        svc.setOn(true)
        svc.restartNow()
        val script = spawned.single()
        assertFalse(script[2].contains("o'brien"))
        assertEquals("/home/o'brien/\$(x)/FileApex", script[3])
    }
}
