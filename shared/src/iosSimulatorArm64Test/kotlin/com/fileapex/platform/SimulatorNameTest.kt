package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class SimulatorNameTest {
    @Test fun theSimulatorCallsItselfIosSimulator() {
        assertEquals("iOS Simulator", platformDeviceName())
    }
}
