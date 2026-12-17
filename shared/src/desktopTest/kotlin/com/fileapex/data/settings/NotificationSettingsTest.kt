package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSettingsTest {
    private val kv = MapKvStore()
    private fun settings() = BaseAppSettings(kv)

    @Test
    fun onlyTheNotesAndTransferNotificationsStartOn() {
        val s = settings()
        assertTrue(s.notifications.notesEnabled.value)
        assertTrue(s.notifications.fileTransferEnabled.value)
        assertFalse(s.notifications.driveRelayEnabled.value)
        assertFalse(s.notifications.notesPromptShownFlow.value)
        assertFalse(s.notifications.broadcastEnabled.value)
        assertFalse(s.notifications.disclosureAccepted.value)
        assertFalse(s.notifications.broadcastSyncDismissal.value)
        assertFalse(s.notifications.broadcastVerificationCodes.value)
        assertFalse(s.notifications.devicePopups.value)
        assertEquals("", s.notifications.broadcastTargetDeviceId.value)
        assertTrue(s.notifications.broadcastApps.value.isEmpty())
    }

    @Test
    fun aSwitchedOffNotesToggleStaysOffAfterARestart() {
        settings().notifications.setNotesEnabled(false)
        assertFalse(settings().notifications.notesEnabled.value)
    }

    @Test
    fun everyChoiceSurvivesARestart() {
        val first = settings()
        first.notifications.setFileTransferEnabled(true)
        first.notifications.setDriveRelayEnabled(true)
        first.notifications.setNotesPromptShown(true)
        first.notifications.setBroadcastEnabled(true)
        first.notifications.setBroadcastTargetDeviceId("fx-a")
        first.notifications.setDisclosureAccepted(true)
        first.notifications.setBroadcastSyncDismissal(true)
        first.notifications.setBroadcastVerificationCodes(true)
        first.notifications.setDevicePopups(true)
        first.notifications.setBroadcastApps(setOf(" com.a ", "", "com.b"))
        val second = settings()
        assertTrue(second.notifications.fileTransferEnabled.value)
        assertTrue(second.notifications.driveRelayEnabled.value)
        assertTrue(second.notifications.notesPromptShownFlow.value)
        assertTrue(second.notifications.broadcastEnabled.value)
        assertEquals("fx-a", second.notifications.broadcastTargetDeviceId.value)
        assertTrue(second.notifications.disclosureAccepted.value)
        assertTrue(second.notifications.broadcastSyncDismissal.value)
        assertTrue(second.notifications.broadcastVerificationCodes.value)
        assertTrue(second.notifications.devicePopups.value)
        assertEquals(setOf("com.a", "com.b"), second.notifications.broadcastApps.value)
    }

    @Test
    fun someoneWhoSharedBeforeTheDisclosureExistedCountsAsHavingAcceptedIt() {
        kv.putBoolean(BaseAppSettings.KEY_NOTIFICATION_BROADCAST_ENABLED, true)
        assertTrue(settings().notifications.disclosureAccepted.value)
        assertTrue(kv.getBoolean(BaseAppSettings.KEY_NOTIFICATION_DISCLOSURE_ACCEPTED, false))
    }

    @Test
    fun resetToDefaultsPutsEverythingBack() {
        val s = settings()
        s.notifications.setNotesEnabled(false)
        s.notifications.setFileTransferEnabled(false)
        s.notifications.setBroadcastApps(setOf("com.a"))
        s.resetToDefaults()
        assertTrue(s.notifications.notesEnabled.value)
        assertTrue(s.notifications.fileTransferEnabled.value)
        assertTrue(s.notifications.broadcastApps.value.isEmpty())
        assertTrue(settings().notifications.notesEnabled.value)
    }
}
