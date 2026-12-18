package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Type=notify unit is only "started" once the service says so, so systemctl, the CLI and the restart helper never see a half-started service. */
class SystemdNotifyTest {
    private val ran = mutableListOf<List<String>>()

    @Test fun outsideSystemdNothingIsRun() {
        assertFalse(SystemdNotify.ready(env = { null }, run = { ran += it; 0 }))
        assertTrue(ran.isEmpty())
    }

    @Test fun underSystemdReadinessIsReportedOnce() {
        assertTrue(SystemdNotify.ready(env = { if (it == "NOTIFY_SOCKET") "/run/user/1000/systemd/notify" else null }, run = { ran += it; 0 }))
        assertEquals(listOf(listOf("systemd-notify", "--ready")), ran)
    }

    @Test fun aNotifierThatFailsIsReportedAsNotSentAndNeverThrows() {
        val socket = { name: String -> if (name == "NOTIFY_SOCKET") "/run/x" else null }
        assertFalse(SystemdNotify.ready(env = socket, run = { 1 }))
        assertFalse(SystemdNotify.ready(env = socket, run = { throw java.io.IOException("no systemd-notify") }))
    }
}
