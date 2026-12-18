package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateAndGoogleSettingsTest {
    private val kv = MapKvStore()
    private fun settings() = BaseAppSettings(kv)

    @Test
    fun updateChecksStartOnDailyWithNothingSkipped() {
        val s = settings()
        assertTrue(s.updateCheck.enabled.value)
        assertEquals(UpdateCheckUnit.Days, s.updateCheck.intervalUnit.value)
        assertEquals(1, s.updateCheck.intervalAmount.value)
        assertEquals(0L, s.updateCheck.lastCheckEpochMs.value)
        assertEquals("", s.updateCheck.skippedVersion.value)
        assertFalse(s.updateCheck.promptShown.value)
    }

    @Test
    fun anInstallThatAnsweredNoToTheOldPromptStaysOff() {
        kv.putBoolean(BaseAppSettings.KEY_UPDATE_CHECK_PROMPT_SHOWN, true)
        assertFalse(settings().updateCheck.enabled.value)
    }

    @Test
    fun anInstallThatNeverAnsweredTheOldPromptIsOn() {
        assertTrue(settings().updateCheck.enabled.value)
    }

    @Test
    fun turningUpdateChecksOffSurvivesARestartAndResetRestoresTheDefault() {
        val first = settings()
        first.updateCheck.setEnabled(false)
        assertFalse(settings().updateCheck.enabled.value)
        first.resetToDefaults()
        assertTrue(first.updateCheck.enabled.value)
        assertTrue(settings().updateCheck.enabled.value)
    }

    @Test
    fun updateChoicesSurviveARestartAndTheIntervalIsSanitized() {
        val first = settings()
        first.updateCheck.setEnabled(true)
        first.updateCheck.setInterval(UpdateCheckUnit.Days, 0)
        first.updateCheck.setLastCheck(123L)
        first.updateCheck.setSkippedVersion("  0.22.0 ")
        first.updateCheck.setPromptShown(true)
        val second = settings()
        assertTrue(second.updateCheck.enabled.value)
        assertEquals(UpdateCheckFrequency.sanitizeAmount(UpdateCheckUnit.Days, 0), second.updateCheck.intervalAmount.value)
        assertEquals(123L, second.updateCheck.lastCheckEpochMs.value)
        assertEquals("0.22.0", second.updateCheck.skippedVersion.value)
        assertTrue(second.updateCheck.promptShown.value)
    }

    @Test
    fun googleFieldsAreTrimmedAndSurviveARestart() {
        val first = settings()
        first.googleAccount.setLinked(true)
        first.googleAccount.setEmail(" a@example.com ")
        first.googleAccount.setUid(" uid-1 ")
        first.googleAccount.setRestorePending(true)
        first.googleAccount.setBackupEmailHint(" b@example.com ")
        val second = settings()
        assertTrue(second.googleAccount.linked.value)
        assertEquals("a@example.com", second.googleAccount.email.value)
        assertEquals("uid-1", second.googleAccount.uid.value)
        assertTrue(second.googleAccount.restorePending.value)
        assertEquals("b@example.com", second.googleAccount.backupEmailHint.value)
    }

    @Test
    fun unlinkingGoogleClearsTheAccountFields() {
        val s = settings()
        s.googleAccount.setLinked(true)
        s.googleAccount.setEmail("a@example.com")
        s.googleAccount.setUid("uid-1")
        s.googleAccount.setRestorePending(true)
        s.googleAccount.setBackupEmailHint("b@example.com")
        s.googleAccount.setLinked(false)
        val again = settings()
        listOf(s, again).forEach {
            assertFalse(it.googleAccount.linked.value)
            assertEquals("", it.googleAccount.email.value)
            assertEquals("", it.googleAccount.uid.value)
            assertFalse(it.googleAccount.restorePending.value)
            assertEquals("", it.googleAccount.backupEmailHint.value)
        }
    }

    @Test
    fun resetToDefaultsClearsBoth() {
        val s = settings()
        s.updateCheck.setEnabled(false)
        s.googleAccount.setLinked(true)
        s.googleAccount.setEmail("a@example.com")
        s.resetToDefaults()
        assertTrue(s.updateCheck.enabled.value)
        assertFalse(s.googleAccount.linked.value)
        assertEquals("", s.googleAccount.email.value)
    }
}
