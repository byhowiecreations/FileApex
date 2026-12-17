package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPersistenceSettingsTest {
    private val kv = MapKvStore()

    @Test
    fun backgroundPersistenceAndRebootLaunchStartOnAndDesktopAutostartStartsOff() {
        val s = BaseAppSettings(kv)
        assertTrue(s.background.serviceWatchdog.value)
        assertTrue(s.background.autoLaunchOnReboot.value)
        assertFalse(s.desktop.autostart.value)
    }

    @Test
    fun theRebootLaunchChoiceIsItsOwnAndNoLongerFollowsTheWatchdog() {
        BaseAppSettings(kv).background.setServiceWatchdog(false)
        assertTrue(BaseAppSettings(kv).background.autoLaunchOnReboot.value)
        BaseAppSettings(kv).background.setAutoLaunchOnReboot(false)
        assertFalse(BaseAppSettings(kv).background.autoLaunchOnReboot.value)
        assertFalse(BaseAppSettings(kv).background.serviceWatchdog.value)
    }
}
