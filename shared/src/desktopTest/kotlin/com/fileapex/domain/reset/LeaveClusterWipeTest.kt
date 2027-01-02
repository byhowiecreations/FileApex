package com.fileapex.domain.reset

import com.fileapex.data.settings.ExplorerViewMode
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.BaseAppSettings
import com.fileapex.data.settings.BulletinBoardStyle
import com.fileapex.data.settings.BulletinRemoteFilePurgePreference
import com.fileapex.data.settings.DesktopLayoutMode
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.data.settings.DriveRelayMaxMb
import com.fileapex.data.settings.PinIdleTimeout
import com.fileapex.data.settings.SettingsKvStore
import com.fileapex.domain.clipboard.ClipboardShareMode
import com.fileapex.domain.diagnostics.DeviceDiagnosticsFormatter
import com.fileapex.domain.pairing.RemovedDeviceRecord
import com.fileapex.domain.presence.RouteKind
import com.fileapex.platform.formatHostFileSize
import com.fileapex.update.currentAppVersionCode
import com.fileapex.update.currentAppVersionName
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaveClusterWipeTest {

    private class InMemoryKvStore : SettingsKvStore {
        val map = mutableMapOf<String, Any>()
        var clearCalled = false

        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun getBoolean(key: String, default: Boolean): Boolean = (map[key] as? Boolean) ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun getString(key: String, default: String): String = (map[key] as? String) ?: default
        override fun putString(key: String, value: String) { map[key] = value }
        override fun getInt(key: String, default: Int): Int = (map[key] as? Int) ?: default
        override fun putInt(key: String, value: Int) { map[key] = value }
        override fun getLong(key: String, default: Long): Long = (map[key] as? Long) ?: default
        override fun putLong(key: String, value: Long) { map[key] = value }
        override fun keys(prefix: String): List<String> = map.keys.filter { it.startsWith(prefix) }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() {
            clearCalled = true
            map.clear()
        }
    }

    @Test
    fun `resetToDefaults clears store and restores pristine settings state`() {
        val store = InMemoryKvStore()
        val settings = BaseAppSettings(store)

        // Modify some settings to non-default state
        settings.googleAccount.setLinked(true)
        settings.googleAccount.setEmail("user@example.com")
        settings.clipboard.setSharingEnabled(true)
        settings.clipboard.setShareMode(ClipboardShareMode.ALL)
        settings.pin.setRequiredEnabled(true)
        settings.pin.setDevicePin("1234")
        settings.appearance.setTheme(AppTheme.FLUX_GLASS)
        settings.appearance.setBulletinBoardStyle(BulletinBoardStyle.IOS_MODERN)
        settings.cellular.setEnabled(true)
        settings.driveRelay.setEnabled(true)

        assertTrue(settings.googleAccount.linked.value)
        assertEquals("user@example.com", settings.googleAccount.email.value)
        assertTrue(settings.clipboard.sharingEnabled.value)
        assertEquals(ClipboardShareMode.ALL, settings.clipboard.shareMode.value)
        assertTrue(settings.pin.requiredEnabled.value)
        assertEquals("1234", settings.pin.devicePin.value)
        assertEquals(AppTheme.FLUX_GLASS, settings.appearance.theme.value)
        assertEquals(BulletinBoardStyle.IOS_MODERN, settings.appearance.bulletinBoardStyle.value)
        assertTrue(settings.cellular.enabled.value)
        assertTrue(settings.driveRelay.enabled.value)

        // Execute resetToDefaults
        settings.resetToDefaults()

        // Verify store was cleared
        assertTrue(store.clearCalled)
        assertTrue(store.map.isEmpty())

        // Verify flows are reset to pristine defaults
        assertFalse(settings.googleAccount.linked.value)
        assertEquals("", settings.googleAccount.email.value)
        assertFalse(settings.clipboard.sharingEnabled.value)
        assertEquals(ClipboardShareMode.COMPANION, settings.clipboard.shareMode.value)
        assertFalse(settings.pin.requiredEnabled.value)
        assertEquals("", settings.pin.devicePin.value)
        assertEquals(PinIdleTimeout.DEFAULT, settings.pin.idleTimeout.value)
        assertEquals(AppTheme.DEFAULT, settings.appearance.theme.value)
        assertEquals(BulletinBoardStyle.DEFAULT, settings.appearance.bulletinBoardStyle.value)
        assertFalse(settings.cellular.enabled.value)
        assertFalse(settings.driveRelay.enabled.value)
        assertEquals(DriveRelayMaxMb.DEFAULT, settings.driveRelay.maxMb.value)
        assertEquals(DesktopLayoutMode.DEFAULT, settings.desktop.layoutMode.value)
        assertEquals(DesktopUiStyle.DEFAULT, settings.desktop.uiStyle.value)
        assertEquals(ExplorerViewMode.List, settings.explorer.viewMode.value)
        assertEquals(ExplorerViewMode.List, settings.explorer.devicesViewMode.value)
        assertEquals(BulletinRemoteFilePurgePreference.UNCONFIGURED, settings.bulletin.remoteFilePurgePreference.value)
    }

    @Test
    fun `removed device record serializes and deserializes cleanly for cluster remove endpoint`() {
        val record = RemovedDeviceRecord(
            deviceId = "test-device-uuid-1234",
            publicKeyHash = "",
            lastKnownIp = "192.168.1.100",
            port = 8080,
            clusterVersion = 1700000000000L,
            removedAt = 1700000000000L
        )

        val json = Json { ignoreUnknownKeys = true }
        val encoded = json.encodeToString(RemovedDeviceRecord.serializer(), record)
        val decoded = json.decodeFromString(RemovedDeviceRecord.serializer(), encoded)

        assertEquals("test-device-uuid-1234", decoded.deviceId)
        assertEquals(8080, decoded.port)
        assertEquals(1700000000000L, decoded.clusterVersion)
        assertEquals(1700000000000L, decoded.removedAt)
    }

    @Test
    fun `demo devices support in-memory rename, remove, and simulated diagnostics`() {
        val demo = com.fileapex.domain.demo.DemoModeState
        demo.launchDemo()
        assertTrue(demo.isDemoModeActive.value)
        assertEquals(2, demo.demoDeviceRows.value.size)

        // Rename demo device
        demo.renameDemoDevice("demo_macbook", "Office MacBook")
        val renamed = demo.demoDeviceRows.value.first { it.deviceId == "demo_macbook" }
        assertEquals("Office MacBook", renamed.deviceName)
        assertEquals("Office MacBook", demo.getBrowseTarget("demo_macbook").displayName)

        // Simulated diagnostics
        val macDiag = demo.getDemoDeviceDiagnostics("demo_macbook")
        assertEquals("macOS", macDiag.platform)
        assertEquals("Office MacBook", macDiag.device.model)
        assertNotNull(macDiag.battery.levelPercent)
        assertNotNull(macDiag.storage.totalBytes)

        val tabDiag = demo.getDemoDeviceDiagnostics("demo_tablet")
        assertEquals("Android", tabDiag.platform)
        assertEquals("Google", tabDiag.device.make)
        assertNotNull(tabDiag.battery.levelPercent)

        // Remove demo device
        demo.removeDemoDevice("demo_macbook")
        assertEquals(1, demo.demoDeviceRows.value.size)
        assertEquals("demo_tablet", demo.demoDeviceRows.value[0].deviceId)

        // Relaunching demo restores defaults
        demo.launchDemo()
        assertEquals(2, demo.demoDeviceRows.value.size)
        assertEquals("MacBook Pro 16\"", demo.demoDeviceRows.value[0].deviceName)
        demo.exitDemo()
        assertFalse(demo.isDemoModeActive.value)
    }

    @Test
    fun `demo devices expose memory, current app version, and network in diagnostics`() {
        val demo = com.fileapex.domain.demo.DemoModeState
        demo.launchDemo()
        try {
            val expectedVersion = currentAppVersionName()
            val expectedCode = currentAppVersionCode()
            assertEquals(2, demo.demoDeviceRows.value.size)
            demo.demoDeviceRows.value.forEach { row ->
                assertEquals(expectedVersion, row.appVersion)
                assertEquals(expectedCode, row.appVersionCode)
                assertEquals(RouteKind.Lan, row.reachedBy)
            }
            listOf("demo_macbook", "demo_tablet").forEach { id ->
                val diag = demo.getDemoDeviceDiagnostics(id)
                assertTrue("$id total memory > 0", (diag.memory.totalBytes ?: 0L) > 0L)
                assertTrue("$id available memory > 0", (diag.memory.availableBytes ?: 0L) > 0L)
                assertTrue("$id used memory > 0", (diag.memory.usedBytes ?: 0L) > 0L)
                assertEquals(expectedVersion, diag.app.versionName)
                assertEquals(expectedCode, diag.app.versionCode)
                assertEquals("Wi-Fi", diag.network.interfaceType)
            }
            val tabletDiag = demo.getDemoDeviceDiagnostics("demo_tablet")
            assertEquals("128 GB", formatHostFileSize(tabletDiag.storage.totalBytes!!, 1000))
            assertEquals("46 GB", formatHostFileSize(tabletDiag.storage.usedBytes!!, 1000))
            assertEquals("8 GB", formatHostFileSize(tabletDiag.memory.totalBytes!!, 1000))
            val macDiag = demo.getDemoDeviceDiagnostics("demo_macbook")
            assertEquals("1 TB", formatHostFileSize(macDiag.storage.totalBytes!!, 1000))
            assertEquals("16 GB", formatHostFileSize(macDiag.memory.totalBytes!!, 1000))
            assertTrue(DeviceDiagnosticsFormatter.memorySummary(tabletDiag.memory).contains("GB"))
        } finally {
            demo.exitDemo()
        }
    }
}
