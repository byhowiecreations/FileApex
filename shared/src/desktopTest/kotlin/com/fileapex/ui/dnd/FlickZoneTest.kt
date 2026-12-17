package com.fileapex.ui.dnd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlickZoneTest {
    @Test
    fun theZoneIsTheTopBandOfTheScreenInPixels() {
        val density = 3f
        val bottom = FlickZone.HEIGHT_DP * density
        assertTrue(FlickZone.contains(0f, density))
        assertTrue(FlickZone.contains(bottom, density))
        assertFalse(FlickZone.contains(bottom + 1f, density))
        assertFalse(FlickZone.contains(-1f, density))
    }

    @Test
    fun theBandScalesWithTheDisplayDensity() {
        assertEquals(true, FlickZone.contains(200f, 2.5f))
        assertEquals(false, FlickZone.contains(200f, 1.5f))
    }

    @Test
    fun proximityRampsFromZeroOutsideApproachToOneInsideZone() {
        val density = 2f
        val zoneBottom = FlickZone.HEIGHT_DP * density
        val approachBottom = FlickZone.APPROACH_HEIGHT_DP * density
        assertEquals(1f, FlickZone.proximity(0f, density), 0.001f)
        assertEquals(1f, FlickZone.proximity(zoneBottom, density), 0.001f)
        val mid = FlickZone.proximity((zoneBottom + approachBottom) / 2f, density)
        assertTrue(mid in 0.45f..0.55f)
        assertEquals(0f, FlickZone.proximity(approachBottom, density), 0.001f)
        assertEquals(0f, FlickZone.proximity(approachBottom + 100f, density), 0.001f)
    }

    @Test
    fun upwardSpeedMeasuresPixelsPerSecondAcrossWindow() {
        val samples = listOf(
            FlickGesture.Sample(100f, 400f, 0L),
            FlickGesture.Sample(102f, 250f, 100L)
        )
        assertEquals(1_500f, FlickGesture.upwardSpeedPxPerSec(samples, 120L), 1f)
        assertEquals(0f, FlickGesture.upwardSpeedPxPerSec(emptyList(), 120L), 0.001f)
    }
}
