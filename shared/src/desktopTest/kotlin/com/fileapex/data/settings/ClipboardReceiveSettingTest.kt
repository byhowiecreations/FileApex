package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Receiving is on unless the person said no; sending waits for a yes. */
class ClipboardReceiveSettingTest {
    private val kv = MapKvStore()
    private fun clipboard() = BaseAppSettings(kv).clipboard

    @Test
    fun aNewInstallReceivesButDoesNotShare() {
        assertTrue(clipboard().receiveEnabled.value)
        assertFalse(clipboard().sharingEnabled.value)
    }

    @Test
    fun anInstallThatSharedKeepsReceiving() {
        kv.putBoolean(BaseAppSettings.KEY_CLIPBOARD_SHARING, true)
        assertTrue(clipboard().receiveEnabled.value)
    }

    @Test
    fun whoeverTurnedTheOldSwitchOffStaysOff() {
        kv.putBoolean(BaseAppSettings.KEY_CLIPBOARD_SHARING, false)
        assertFalse(clipboard().receiveEnabled.value)
    }

    @Test
    fun whoeverDeclinedTheOldPromptStaysOff() {
        kv.putBoolean(BaseAppSettings.KEY_CLIPBOARD_OPT_IN_PROMPT_SHOWN, true)
        assertFalse(clipboard().receiveEnabled.value)
    }

    @Test
    fun theOldSwitchIsReadOnceOnly() {
        clipboard().run { setSharingEnabled(true); setSharingEnabled(false) }
        assertTrue(clipboard().receiveEnabled.value)
    }

    @Test
    fun theChoiceSurvivesARestartAndDoesNotTouchSharing() {
        clipboard().run { setSharingEnabled(true); setReceiveEnabled(false) }
        assertFalse(clipboard().receiveEnabled.value)
        assertTrue(clipboard().sharingEnabled.value)
    }

    @Test
    fun aResetReceivesAgainAlsoAfterARestart() {
        val settings = BaseAppSettings(kv)
        settings.clipboard.setReceiveEnabled(false)
        settings.resetToDefaults()
        assertTrue(settings.clipboard.receiveEnabled.value)
        settings.clipboard.setSharingEnabled(true)
        settings.clipboard.setSharingEnabled(false)
        assertTrue(clipboard().receiveEnabled.value)
    }
}
