package com.fileapex.domain.peer

import com.fileapex.presentation.DeviceListRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceListRowVersionTest {
    @Test
    fun theCardShowsTheDisplayVersionButKeepsTheClientVersionForLogic() {
        val row = DeviceListRow(deviceId = "d", deviceName = "Docker OMV", online = true, appVersion = "docker", displayVersion = "0.19.6a", lastSeenEpochMs = 0L)
        assertTrue(row.subtitle, row.subtitle.endsWith("v0.19.6a"))
        assertEquals("docker", row.appVersion)
        val plain = DeviceListRow(deviceId = "d", deviceName = "Docker OMV", online = true, appVersion = "docker", lastSeenEpochMs = 0L)
        assertTrue(plain.subtitle, plain.subtitle.endsWith("vdocker"))
    }
}
