package com.fileapex.cli

import com.fileapex.platform.DesktopHeadless
import com.fileapex.platform.DesktopServiceInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CliServiceCommandTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()
    private val forwarded = mutableListOf<List<String>>()
    private var forwardResult: Int? = null
    private var started = 0

    private fun command(executable: String? = "/opt/FileApex") = CliServiceCommand(
        installer = DesktopServiceInstaller(temp.newFolder(), temp.newFolder(), executable, { true }) { 0 },
        forward = { args -> forwarded += args; forwardResult },
        startService = { started++; true },
        logs = { out += "log line"; 0 },
        out = { out += it },
        err = { err += it }
    )

    @Test
    fun enableAndDisableReportTheInstallerOutcome() {
        val cli = command()

        assertEquals(0, cli.run(listOf("enable")))
        assertEquals(0, cli.run(listOf("disable")))
        assertEquals(2, out.size)
    }

    @Test
    fun aRefusedEnableExitsNonZeroOnStderr() {
        val cli = command(executable = null)

        assertEquals(1, cli.run(listOf("enable")))
        assertTrue(err.isNotEmpty())
        assertTrue(out.isEmpty())
    }

    @Test
    fun statusAsksTheRunningAppAndPassesItsExitCodeOn() {
        forwardResult = 0

        assertEquals(0, command().run(listOf("status")))
        assertEquals(listOf(listOf("service", "status")), forwarded)
    }

    @Test
    fun statusWithNoAppRunningSaysSoAndExitsThree() {
        forwardResult = null

        assertEquals(3, command().run(listOf("status")))
        assertTrue(out.single().contains("not running"))
    }

    @Test
    fun stoppingWhenNothingRunsIsNotAnError() {
        forwardResult = null

        assertEquals(0, command().run(listOf("stop")))
        assertTrue(out.single().contains("not running"))
    }

    @Test
    fun startDoesNothingWhenFileApexIsAlreadyRunning() {
        forwardResult = 0

        assertEquals(0, command().run(listOf("start")))
        assertEquals(0, started)
    }

    @Test
    fun startStartsTheServiceWhenNothingRuns() {
        forwardResult = null

        assertEquals(0, command().run(listOf("start")))
        assertEquals(1, started)
    }

    @Test
    fun logsAndAnUnknownWordAreHandled() {
        val cli = command()

        assertEquals(0, cli.run(listOf("logs")))
        assertEquals("log line", out.single())
        assertEquals(2, cli.run(listOf("restart")))
        assertEquals(2, cli.run(emptyList()))
        assertTrue(err.any { it.contains("Usage") })
    }

    @Test
    fun theRunningAppAnswersStatusAsAServiceOrAsAWindowApp() {
        val service = DesktopHeadless({ }, { }, { }, { }) { }
        val statusLines = mutableListOf<String>()

        assertEquals(0, CliServiceOwner.run(listOf("status"), service) { statusLines += it })
        assertEquals(0, CliServiceOwner.run(listOf("status"), null) { statusLines += it })

        assertTrue(statusLines[0].contains("background service"))
        assertTrue(statusLines[1].contains("with a window"))
    }

    @Test
    fun onlyAServiceCanBeStoppedFromTheCli() {
        val stopped = java.util.concurrent.CountDownLatch(1)
        val service = DesktopHeadless({ }, { }, { }, { }) { stopped.countDown() }
        Thread { service.run() }.apply { isDaemon = true; start() }
        Thread.sleep(100)

        assertEquals(0, CliServiceOwner.run(listOf("stop"), service) { })
        assertTrue(stopped.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val lines = mutableListOf<String>()
        assertEquals(1, CliServiceOwner.run(listOf("stop"), null) { lines += it })
        assertFalse(lines.isEmpty())
    }

    @Test
    fun statusNamesAnAvailableUpdateAndSaysItIsInstalledFromTheWindow() {
        val service = DesktopHeadless({ }, { }, { }, { }) { }
        val withUpdate = mutableListOf<String>()
        val without = mutableListOf<String>()

        assertEquals(0, CliServiceOwner.run(listOf("status"), service, { "0.24.0" }) { withUpdate += it })
        assertEquals(0, CliServiceOwner.run(listOf("status"), service, { null }) { without += it })

        assertTrue(withUpdate.joinToString("\n"), withUpdate.any { it.contains("0.24.0") && it.contains("window") })
        assertEquals(1, without.size)
    }
}
