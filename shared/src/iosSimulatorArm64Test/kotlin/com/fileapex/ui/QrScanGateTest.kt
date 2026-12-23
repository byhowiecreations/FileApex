package com.fileapex.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QrScanGateTest {
    @Test fun theFirstCodeIsAcceptedTrimmedAndTheRestAreIgnoredUntilReset() {
        val gate = QrScanGate()
        assertEquals("fileapex://pair", gate.accept("  fileapex://pair \n"))
        assertNull(gate.accept("another"))
        gate.reset()
        assertEquals("another", gate.accept("another"))
    }

    @Test fun blankReadsAreIgnoredAndDoNotUseUpTheGate() {
        val gate = QrScanGate()
        assertNull(gate.accept("   "))
        assertNull(gate.accept(null))
        assertEquals("x", gate.accept("x"))
    }

    @Test fun nothingIsAcceptedWhileScanningIsOff() {
        val gate = QrScanGate()
        gate.enabled = false
        assertNull(gate.accept("x"))
        gate.enabled = true
        assertEquals("x", gate.accept("x"))
    }
}
