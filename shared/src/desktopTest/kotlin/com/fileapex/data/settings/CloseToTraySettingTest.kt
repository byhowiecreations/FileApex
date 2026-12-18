package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import com.fileapex.platform.DesktopTraySupport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseToTraySettingTest {
    private val kv = MapKvStore()

    @Test
    fun closingTheWindowHidesItToTheTrayUntilTheUserTurnsThatOff() {
        assertTrue(BaseAppSettings(kv).desktop.closeToTray.value)

        BaseAppSettings(kv).desktop.setCloseToTray(false)

        assertFalse(BaseAppSettings(kv).desktop.closeToTray.value)
    }

    @Test
    fun theCloseButtonHidesOnlyWhenATrayExistsAndTheSettingIsOn() {
        assertTrue(DesktopTraySupport.hidesOnClose(trayInstalled = true, closeToTray = true))
        assertFalse(DesktopTraySupport.hidesOnClose(trayInstalled = true, closeToTray = false))
        assertFalse(DesktopTraySupport.hidesOnClose(trayInstalled = false, closeToTray = true))
    }
}
