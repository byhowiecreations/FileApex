package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class IosDisplayTest {
    @Test fun resolutionIsWidthByHeightInPixels() {
        assertEquals("1206x2622", resolutionLabel(1206.0, 2622.0))
    }

    @Test fun brightnessIsAWholePercent() {
        assertEquals(0, brightnessPercentOf(0.0))
        assertEquals(50, brightnessPercentOf(0.5))
        assertEquals(100, brightnessPercentOf(1.0))
    }

    @Test fun theLiveScreenReportsASizeAndARefreshRate() {
        val display = platformDisplayDiagnostics()
        assertNotNull(display.refreshRateHz)
        assertEquals(true, display.resolution.contains('x'))
    }
}
