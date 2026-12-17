package com.fileapex.data.settings

import com.fileapex.domain.clipboard.ClipboardShareMode
import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardSettingsTest {
    private val kv = MapKvStore()
    private fun settings() = BaseAppSettings(kv)

    @Test
    fun everythingStartsOffExceptImagesAndTheModeIsUnset() {
        val s = settings()
        assertFalse(s.clipboard.sharingEnabled.value)
        assertFalse(s.clipboard.disclosureAcknowledged.value)
        assertFalse(s.clipboard.accessibilityDisclosureAcknowledged.value)
        assertFalse(s.clipboard.installPackagesDisclosureAcknowledged.value)
        assertFalse(s.clipboard.multiCopyIntroAcknowledged.value)
        assertFalse(s.clipboard.targetConfigured.value)
        assertFalse(s.clipboard.optInPromptShown.value)
        assertFalse(s.clipboard.viaCellularEnabled.value)
        assertFalse(s.clipboard.accessibilityEnabled.value)
        assertFalse(s.clipboard.sendNotificationEnabled.value)
        assertFalse(s.clipboard.shizukuEnabled.value)
        assertFalse(s.clipboard.autoSendEnabled.value)
        assertTrue(s.clipboard.imagesEnabled.value)
        assertEquals(ClipboardShareMode.UNSET, s.clipboard.shareMode.value)
        assertTrue(s.clipboard.targetDeviceIds.value.isEmpty())
    }

    @Test
    fun everyChoiceSurvivesARestart() {
        val first = settings()
        first.clipboard.setSharingEnabled(true)
        first.clipboard.setDisclosureAcknowledged(true)
        first.clipboard.setAccessibilityDisclosureAcknowledged(true)
        first.clipboard.setInstallPackagesDisclosureAcknowledged(true)
        first.clipboard.setMultiCopyIntroAcknowledged(true)
        first.clipboard.setTargetConfigured(true)
        first.clipboard.setOptInPromptShown(true)
        first.clipboard.setViaCellularEnabled(true)
        first.clipboard.setAccessibilityEnabled(true)
        first.clipboard.setSendNotificationEnabled(true)
        first.clipboard.setShizukuEnabled(true)
        first.clipboard.setAutoSendEnabled(true)
        first.clipboard.setImagesEnabled(false)
        first.clipboard.setShareMode(ClipboardShareMode.entries.first { it != ClipboardShareMode.UNSET })
        val second = settings()
        assertTrue(second.clipboard.sharingEnabled.value)
        assertTrue(second.clipboard.disclosureAcknowledged.value)
        assertTrue(second.clipboard.accessibilityDisclosureAcknowledged.value)
        assertTrue(second.clipboard.installPackagesDisclosureAcknowledged.value)
        assertTrue(second.clipboard.multiCopyIntroAcknowledged.value)
        assertTrue(second.clipboard.targetConfigured.value)
        assertTrue(second.clipboard.optInPromptShown.value)
        assertTrue(second.clipboard.viaCellularEnabled.value)
        assertTrue(second.clipboard.accessibilityEnabled.value)
        assertTrue(second.clipboard.sendNotificationEnabled.value)
        assertTrue(second.clipboard.shizukuEnabled.value)
        assertTrue(second.clipboard.autoSendEnabled.value)
        assertFalse(second.clipboard.imagesEnabled.value)
        assertEquals(first.clipboard.shareMode.value, second.clipboard.shareMode.value)
        assertTrue(first.clipboard.shareMode.value != ClipboardShareMode.UNSET)
    }

    @Test
    fun targetDevicesAreTrimmedAddedAndRemovedAndSurviveARestart() {
        val first = settings()
        first.clipboard.setTargetDevice("  fx-a ", true)
        first.clipboard.setTargetDevice("fx-b", true)
        first.clipboard.setTargetDevice("   ", true)
        first.clipboard.setTargetDevice("fx-b", false)
        assertEquals(setOf("fx-a"), first.clipboard.targetDeviceIds.value)
        assertEquals(setOf("fx-a"), settings().clipboard.targetDeviceIds.value)
        first.clipboard.setTargetDeviceIds(setOf("fx-c", "fx-d"))
        assertEquals(setOf("fx-c", "fx-d"), settings().clipboard.targetDeviceIds.value)
    }

    @Test
    fun resetToDefaultsPutsEverythingBack() {
        val s = settings()
        s.clipboard.setSharingEnabled(true)
        s.clipboard.setImagesEnabled(false)
        s.clipboard.setTargetDevice("fx-a", true)
        s.clipboard.setShareMode(ClipboardShareMode.entries.first { it != ClipboardShareMode.UNSET })
        s.resetToDefaults()
        assertFalse(s.clipboard.sharingEnabled.value)
        assertTrue(s.clipboard.imagesEnabled.value)
        assertTrue(s.clipboard.targetDeviceIds.value.isEmpty())
        assertEquals(ClipboardShareMode.UNSET, s.clipboard.shareMode.value)
    }
}
