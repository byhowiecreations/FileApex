package com.fileapex.data.settings

import com.fileapex.domain.companion.companionAmong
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

    /** The app copies in the background too, where no Home is on screen to say which device it shows. */
    @Test
    fun theDeviceHomeShowedLastIsRememberedAcrossARestart() {
        val first = settings()
        first.pairLink.setShownDeviceId("fx-ccc")
        first.pairLink.setShownDeviceId("")
        val second = settings()
        assertEquals("fx-ccc", second.companionAmong(listOf("fx-aaa", "fx-ccc")))
        second.companion.setDeviceId("fx-aaa")
        assertEquals("fx-aaa", second.companionAmong(listOf("fx-aaa", "fx-ccc")))
    }
}
