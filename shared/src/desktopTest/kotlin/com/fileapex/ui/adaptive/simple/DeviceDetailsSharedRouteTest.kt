package com.fileapex.ui.adaptive.simple

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDetailsSharedRouteTest {
    private val panel = File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleDeviceDetailsPanel.kt").readText()

    @Test
    fun theSimplePanelShowsTheRouteFromTheSharedReachedByText() {
        assertTrue(panel.contains("rememberReachedByText("))
        assertTrue(panel.contains("stringRes(\"reached_by\")"))
    }

    @Test
    fun theSimplePanelDoesNotBuildItsOwnRouteText() {
        assertFalse(panel.contains("\"Tailscale\""))
        assertFalse(panel.contains("\"Iroh\""))
        assertFalse(panel.contains("device_transport"))
    }
}
