package com.fileapex.data.settings

import com.fileapex.iroh.IrohRelaySetting
import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IrohRelaySettingStoreTest {
    private val store = MapKvStore()
    private val settings = BaseAppSettings(store)

    @Test
    fun nothingSavedMeansNoRelayAndNoChangeTime() {
        assertEquals(IrohRelaySetting(false, "", "", 0L), settings.irohRelay.current())
    }

    @Test
    fun savingByHandStampsTheChangeWithTheCurrentTime() {
        val before = System.currentTimeMillis()
        assertTrue(settings.irohRelay.save(true, "https://relay.example.com", "tok"))
        val saved = settings.irohRelay.current()
        assertEquals(IrohRelaySetting(true, "https://relay.example.com", "tok", saved.changedAtMs), saved)
        assertTrue(saved.changedAtMs in before..System.currentTimeMillis())
    }

    @Test
    fun switchingTheRelayOffByHandIsAChangeToo() {
        settings.irohRelay.save(true, "https://relay.example.com", "tok")
        val first = settings.irohRelay.current().changedAtMs
        Thread.sleep(5)
        settings.irohRelay.save(false, "https://relay.example.com", "tok")
        val off = settings.irohRelay.current()
        assertFalse(off.enabled)
        assertTrue(off.changedAtMs > first)
        assertEquals("https://relay.example.com", off.url)
    }

    @Test
    fun aSettingFromTheClusterKeepsTheSendersTimestampAndTurnsTheRelayOn() {
        settings.irohRelay.apply(IrohRelaySetting(true, "https://relay.example.com", "tok", 5_000L))
        assertTrue(settings.irohRelay.enabled.value)
        assertEquals("https://relay.example.com", settings.irohRelay.url.value)
        assertEquals("tok", settings.irohRelay.token())
        assertEquals(5_000L, settings.irohRelay.current().changedAtMs)
    }

    @Test
    fun aClusterOffKeepsTheSavedAddressAndTokenForNextTime() {
        settings.irohRelay.save(true, "https://relay.example.com", "tok")
        settings.irohRelay.apply(IrohRelaySetting(false, "", "", 9_000_000_000_000L))
        assertFalse(settings.irohRelay.enabled.value)
        assertEquals("https://relay.example.com", settings.irohRelay.url.value)
        assertEquals("tok", settings.irohRelay.token())
        assertEquals(9_000_000_000_000L, settings.irohRelay.current().changedAtMs)
    }

    @Test
    fun theTokenIsStillKeptWhereSecretsAreSealed() {
        assertTrue(BaseAppSettings.SECRET_KEYS.contains(BaseAppSettings.KEY_IROH_RELAY_TOKEN))
    }

    @Test
    fun resettingToDefaultsForgetsTheClusterSettingAndItsTimestamp() {
        settings.irohRelay.apply(IrohRelaySetting(true, "https://relay.example.com", "tok", 5_000L))
        settings.resetToDefaults()
        assertEquals(IrohRelaySetting(false, "", "", 0L).enabled, settings.irohRelay.current().enabled)
        assertEquals(0L, settings.irohRelay.current().changedAtMs)
    }

    // A removed device still knows the relay token the user typed. Nothing can replace it for the user, so the app asks.

    @Test
    fun aRemovalWithTheRelayOnAsksForANewToken() {
        settings.irohRelay.save(true, "https://relay.example.com", "tok")
        assertFalse(settings.irohRelay.tokenReviewDue.value)
        settings.irohRelay.markTokenReview()
        assertTrue(settings.irohRelay.tokenReviewDue.value)
    }

    @Test
    fun aRemovalAsksNothingWhenThereIsNoRelayOrNoToken() {
        settings.irohRelay.markTokenReview()
        assertFalse(settings.irohRelay.tokenReviewDue.value)
        settings.irohRelay.save(true, "https://relay.example.com", "")
        settings.irohRelay.markTokenReview()
        assertFalse(settings.irohRelay.tokenReviewDue.value)
    }

    @Test
    fun aNewTokenSavedByHandOrTakenFromTheClusterClearsTheRequest() {
        settings.irohRelay.save(true, "https://relay.example.com", "tok")
        settings.irohRelay.markTokenReview()
        settings.irohRelay.save(true, "https://relay.example.com", "tok")
        assertTrue("the same token keeps the request", settings.irohRelay.tokenReviewDue.value)
        settings.irohRelay.save(true, "https://relay.example.com", "new")
        assertFalse(settings.irohRelay.tokenReviewDue.value)
        settings.irohRelay.markTokenReview()
        settings.irohRelay.apply(IrohRelaySetting(true, "https://relay.example.com", "newer", 7_000L))
        assertFalse(settings.irohRelay.tokenReviewDue.value)
    }

    @Test
    fun theRequestSurvivesARestart() {
        settings.irohRelay.save(true, "https://relay.example.com", "tok")
        settings.irohRelay.markTokenReview()
        assertTrue(BaseAppSettings(store).irohRelay.tokenReviewDue.value)
    }
}
