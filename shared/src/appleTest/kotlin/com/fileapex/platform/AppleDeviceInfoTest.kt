package com.fileapex.platform

import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.domain.diagnostics.StorageDiagnostics
import com.fileapex.domain.diagnostics.UptimeDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AppleDeviceInfoTest {
    @Test fun theHardwareProfileNamesAppleAndAModel() {
        val profile = localDeviceHardwareProfile()
        assertEquals("ios", profile.os)
        assertEquals("Apple", profile.deviceMake)
        assertTrue(profile.deviceModel.isNotBlank())
        assertEquals("iOS", currentPlatformLabel())
    }

    @Test fun theSummaryCarriesIdentityCoresAndTheAppVersion() {
        val summary = collectPlatformDeviceSummary()
        assertEquals("iOS", summary.platform)
        assertEquals("Apple", summary.device.make)
        assertTrue(summary.device.osBuildVersion.isNotBlank())
        assertTrue((summary.processor.totalCoreCount ?: 0) > 0)
        assertTrue(summary.app.versionName.isNotBlank())
        assertTrue(summary.collectedAtEpochMs > 0)
    }

    @Test fun theFullCollectionIsTheSameShapeAndTheFastBatteryHasNoGuessedLevel() {
        assertEquals(collectPlatformDeviceSummary().device, collectPlatformDeviceDiagnostics(null).device)
        assertNotNull(collectFastBatteryDiagnostics())
    }

    @Test fun theFullCollectionReportsMemoryButNeverStorageOrUptime() {
        val full = collectPlatformDeviceDiagnostics(null)
        assertEquals(StorageDiagnostics(), full.storage)
        assertEquals(UptimeDiagnostics(), full.uptime)
        val memoryTotal = full.memory.totalBytes ?: 0L
        val memoryUsed = full.memory.usedBytes ?: -1L
        assertTrue(memoryTotal > 0L, "memory total")
        assertTrue(memoryUsed in 1L..memoryTotal, "memory used $memoryUsed of $memoryTotal")
        assertTrue((full.memory.availableBytes ?: -1L) in 0L..memoryTotal, "available memory")
    }

    @Test fun theDeviceCanBeRenamedInSettings() {
        assertTrue(supportsDeviceNameSettingsPage())
    }

    @Test fun onlyASimulatorTakesAnotherSharePort() {
        val simulator = mapOf("SIMULATOR_MODEL_IDENTIFIER" to "iPad17,4")
        assertEquals(8080, AppleDeviceInfo.sharePort(simulator))
        assertEquals(8180, AppleDeviceInfo.sharePort(simulator + ("FILEAPEX_SHARE_PORT" to "8180")))
        assertEquals(8080, AppleDeviceInfo.sharePort(simulator + ("FILEAPEX_SHARE_PORT" to "80")))
        assertEquals(8080, AppleDeviceInfo.sharePort(mapOf("FILEAPEX_SHARE_PORT" to "8180")))
    }

    @Test fun thereIsNoFirewallCardOnApple() {
        assertEquals(FirewallInboundStatus.NotApplicable, firewallInboundStatus())
    }

    @Test fun theClipboardRuntimeReportsNothingAndroidOnly() {
        val snapshot = ClipboardRuntimeDiagnostics.snapshot()
        assertTrue(!snapshot.shizukuActive && !snapshot.accessibilityBound && !snapshot.restrictedSettingsRelevant)
        assertTrue(!ClipboardAccessibilityHealth.needsReenable.value)
    }
}
