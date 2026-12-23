package com.fileapex.platform

import platform.Foundation.NSProcessInfoThermalState
import kotlin.test.Test
import kotlin.test.assertEquals

class AppleThermalTest {
    @Test fun eachSystemStateHasTheNameThePeerDiagnosticsUse() {
        assertEquals("Nominal", thermalLabel(NSProcessInfoThermalState.NSProcessInfoThermalStateNominal))
        assertEquals("Fair", thermalLabel(NSProcessInfoThermalState.NSProcessInfoThermalStateFair))
        assertEquals("Serious", thermalLabel(NSProcessInfoThermalState.NSProcessInfoThermalStateSerious))
        assertEquals("Critical", thermalLabel(NSProcessInfoThermalState.NSProcessInfoThermalStateCritical))
    }

    @Test fun theLiveStateIsOneOfTheNamedStates() {
        assertEquals(true, platformThermalDiagnostics().state in setOf("Nominal", "Fair", "Serious", "Critical"))
    }
}
