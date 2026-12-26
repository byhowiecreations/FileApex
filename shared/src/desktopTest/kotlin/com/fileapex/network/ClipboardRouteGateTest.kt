package com.fileapex.network

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading this clipboard needs the sharing switch; putting something on it needs the receiving switch. Never the other way round. */
class ClipboardRouteGateTest {
    private val routes = File("src/commonMain/kotlin/com/fileapex/network/routes/ServerClipboardRoutes.kt").readText()

    private fun route(path: String) = routes.substringAfter("\"$path\")").substringBefore("\n    }\n")

    @Test
    fun readingTheClipboardNeedsSharing() {
        val body = route("/api/v1/clipboard/current")
        assertTrue(body.contains("clipboard.sharingEnabled.value"))
        assertFalse(body.contains("receiveEnabled"))
    }

    @Test
    fun sendingToItNeedsReceiving() {
        val body = route("/api/v1/clipboard/send")
        assertTrue(body.contains("clipboard.receiveEnabled.value"))
        assertFalse(body.contains("clipboard.sharingEnabled"))
    }

    /** Older versions ask this before they send, and would otherwise ask the person to turn sharing on. */
    @Test
    fun theStatusTellsWhetherThisDeviceReceives() {
        assertTrue(route("/api/v1/clipboard/status").contains("sharingEnabled = settings.clipboard.receiveEnabled.value"))
    }
}
