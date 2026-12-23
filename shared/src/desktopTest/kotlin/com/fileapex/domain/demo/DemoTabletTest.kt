package com.fileapex.domain.demo

import com.fileapex.presentation.DeviceIconKind
import com.fileapex.presentation.iconKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DemoTabletTest {

    @Test
    fun `the iPhone demo pairs an iPad and names no other phone maker`() {
        val row = DemoModeState.demoRows("iOS").single { it.deviceId == "demo_tablet" }
        assertEquals("iPad", row.deviceName)
        assertEquals(DeviceIconKind.IPad, row.iconKind())
        val text = row.toString() + DemoModeState.demoTabletDiagnostics("iOS", row.deviceName)
        listOf("pixel", "google", "android", "tensor", "samsung").forEach { assertFalse(it, text.contains(it, ignoreCase = true)) }
    }

    @Test
    fun `the demo iPad reports no storage, as a real one does not`() {
        val storage = DemoModeState.demoTabletDiagnostics("iOS", "iPad").storage
        assertNull(storage.usedBytes)
        assertNull(storage.totalBytes)
    }

    @Test
    fun `the sample documents of the iPhone demo name no other phone platform`() {
        listOf("Project_Summary.pdf", "Quick_Demo.txt", "Sample_Photo.jpg").forEach {
            assertFalse(it, DemoModeState.getDemoPreviewText(it, "iOS").contains("android", ignoreCase = true))
        }
        assertEquals(DemoModeState.DEMO_PDF_CONTENT, DemoModeState.getDemoPreviewText("Project_Summary.pdf", "Android"))
    }

    @Test
    fun `other platforms keep the Pixel Tablet`() {
        listOf("Mac", "Windows", "Linux", "Android").forEach { platform ->
            assertEquals("Pixel Tablet", DemoModeState.demoRows(platform).single { it.deviceId == "demo_tablet" }.deviceName)
            assertEquals("Google", DemoModeState.demoTabletDiagnostics(platform, "Pixel Tablet").device.make)
        }
    }
}
