package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Test

class CompanionSettingsTest {
    private val kv = MapKvStore()
    private fun settings() = BaseAppSettings(kv)

    @Test
    fun startsWithNoCompanion() {
        assertEquals("", settings().companion.deviceId.value)
    }

    @Test
    fun theChoiceSurvivesARestart() {
        settings().companion.setDeviceId("fx-bbb")
        assertEquals("fx-bbb", settings().companion.deviceId.value)
    }

    @Test
    fun clearingTheChoiceStoresNothing() {
        val first = settings()
        first.companion.setDeviceId("fx-bbb")
        first.companion.setDeviceId("")
        assertEquals("", settings().companion.deviceId.value)
    }
}
