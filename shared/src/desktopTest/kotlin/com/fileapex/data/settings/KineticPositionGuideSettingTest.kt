package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KineticPositionGuideSettingTest {
    private val kv = MapKvStore()

    @Test
    fun positionGuidesAreOffByDefault() {
        assertFalse(BaseAppSettings(kv).kinetic.positionGuidesEnabled.value)
    }

    @Test
    fun theChoiceSurvivesARestartAndResetTurnsItOff() {
        val first = BaseAppSettings(kv)
        first.kinetic.setPositionGuidesEnabled(true)
        assertTrue(BaseAppSettings(kv).kinetic.positionGuidesEnabled.value)
        first.resetToDefaults()
        assertFalse(first.kinetic.positionGuidesEnabled.value)
        assertFalse(BaseAppSettings(kv).kinetic.positionGuidesEnabled.value)
    }
}
