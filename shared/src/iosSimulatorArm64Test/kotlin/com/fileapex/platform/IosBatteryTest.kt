package com.fileapex.platform

import platform.UIKit.UIDeviceBatteryState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IosBatteryTest {
    @Test fun statesAreNamedTheWayThePeerDiagnosticsExpectThem() {
        assertEquals("Discharging", chargingLabel(UIDeviceBatteryState.UIDeviceBatteryStateUnplugged))
        assertEquals("Charging", chargingLabel(UIDeviceBatteryState.UIDeviceBatteryStateCharging))
        assertEquals("Full", chargingLabel(UIDeviceBatteryState.UIDeviceBatteryStateFull))
        assertEquals("Unknown", chargingLabel(UIDeviceBatteryState.UIDeviceBatteryStateUnknown))
    }

    @Test fun anUnknownLevelIsNoLevelNotMinusOne() {
        assertNull(levelPercentOf(-1f))
        assertEquals(87, levelPercentOf(0.87f))
        assertEquals(100, levelPercentOf(1f))
    }
}
