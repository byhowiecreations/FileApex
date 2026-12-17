package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferEffectsSettingsTest {
    private val kv = MapKvStore()
    private fun settings() = BaseAppSettings(kv)

    @Test
    fun defaultsMatchOwnerDecisions() {
        val fx = settings().transferEffects
        assertTrue(fx.flickToSendEnabled.value)
        assertTrue(fx.dragToTopEnabled.value)
        assertTrue(fx.arrivalAnimationEnabled.value)
        assertEquals(ArrivalStyle.NotchIsland, fx.arrivalStyle.value)
        assertEquals(ArrivalEdge.TopNotch, fx.arrivalEdge.value)
        assertFalse(fx.arrivalSoundEnabled.value)
        assertTrue(fx.hapticFeedbackEnabled.value)
    }

    @Test
    fun updatesPersistAcrossRestarts() {
        val first = settings().transferEffects
        first.setFlickToSendEnabled(false)
        first.setDragToTopEnabled(false)
        first.setArrivalAnimationEnabled(false)
        first.setArrivalStyle(ArrivalStyle.NotchTuck)
        first.setArrivalEdge(ArrivalEdge.RightEdge)
        first.setArrivalSoundEnabled(true)
        first.setHapticFeedbackEnabled(false)

        val reloaded = settings().transferEffects
        assertFalse(reloaded.flickToSendEnabled.value)
        assertFalse(reloaded.dragToTopEnabled.value)
        assertFalse(reloaded.arrivalAnimationEnabled.value)
        assertEquals(ArrivalStyle.NotchTuck, reloaded.arrivalStyle.value)
        assertEquals(ArrivalEdge.RightEdge, reloaded.arrivalEdge.value)
        assertTrue(reloaded.arrivalSoundEnabled.value)
        assertFalse(reloaded.hapticFeedbackEnabled.value)
    }

    @Test
    fun unknownStoredValuesFallBackToDefaults() {
        kv.putString("transfer_effects_arrival_style", "BROKEN_VALUE")
        kv.putString("transfer_effects_arrival_edge", "NO_SUCH_EDGE")
        val fx = settings().transferEffects
        assertEquals(ArrivalStyle.NotchIsland, fx.arrivalStyle.value)
        assertEquals(ArrivalEdge.TopNotch, fx.arrivalEdge.value)
    }
}
