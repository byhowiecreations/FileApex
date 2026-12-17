package com.fileapex.ui.dnd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlickGestureTest {
    private val config = FlickGesture.Config(minSpeedPxPerSec = 1_200f, maxSidewaysRatio = 0.6f, windowMs = 120L, minTravelPx = 40f)

    private fun s(x: Float, y: Float, t: Long) = FlickGesture.Sample(x, y, t)

    @Test
    fun aFastUpwardFlingIsAFlick() {
        val samples = listOf(s(100f, 900f, 0), s(102f, 860f, 16), s(103f, 800f, 32), s(104f, 720f, 48))
        assertTrue(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun aSlowUpwardDragIsNotAFlick() {
        val samples = listOf(s(100f, 900f, 0), s(100f, 890f, 16), s(100f, 880f, 32), s(100f, 870f, 48))
        assertFalse(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun aFastDownwardFlingIsNotAFlick() {
        val samples = listOf(s(100f, 700f, 0), s(100f, 760f, 16), s(100f, 840f, 32), s(100f, 940f, 48))
        assertFalse(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun aFastSidewaysFlingIsNotAFlick() {
        val samples = listOf(s(100f, 900f, 0), s(160f, 880f, 16), s(240f, 860f, 32), s(330f, 840f, 48))
        assertFalse(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun aSlightlyAngledUpwardFlingStillCounts() {
        val samples = listOf(s(100f, 900f, 0), s(110f, 850f, 16), s(120f, 790f, 32), s(130f, 720f, 48))
        assertTrue(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun oneSampleOrNoSamplesAreNeverAFlick() {
        assertFalse(FlickGesture.isUpwardFlick(emptyList(), config))
        assertFalse(FlickGesture.isUpwardFlick(listOf(s(0f, 0f, 0)), config))
    }

    @Test
    fun aFlingThatStoppedBeforeTheEndIsNotAFlick() {
        val samples = listOf(s(100f, 900f, 0), s(100f, 800f, 16), s(100f, 700f, 32), s(100f, 700f, 200), s(100f, 700f, 300))
        assertFalse(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun tinyFastJitterIsNotAFlick() {
        val samples = listOf(s(100f, 900f, 0), s(100f, 890f, 4), s(100f, 880f, 8), s(100f, 872f, 12))
        assertFalse(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun theTopZoneIsTheBandAtTheTopOfTheScreen() {
        assertTrue(FlickGesture.inTopZone(y = 0f, zoneHeightPx = 200f))
        assertTrue(FlickGesture.inTopZone(y = 200f, zoneHeightPx = 200f))
        assertFalse(FlickGesture.inTopZone(y = 201f, zoneHeightPx = 200f))
        assertFalse(FlickGesture.inTopZone(y = -1f, zoneHeightPx = 200f))
    }

    @Test
    fun speedIsMeasuredOverTheLastWindowOnly() {
        val samples = listOf(s(100f, 900f, 0), s(100f, 899f, 400), s(100f, 860f, 416), s(100f, 800f, 432), s(100f, 720f, 448))
        assertEquals(true, FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun oneMoveSampleIsNotEnoughToDecide() {
        assertEquals(FlickDecision.Undecided, FlickGesture.decide(listOf(s(100f, 900f, 0)), released = false, config = config))
    }

    @Test
    fun threeFastUpwardSamplesAreAFlick() {
        val samples = listOf(s(100f, 900f, 0), s(102f, 850f, 16), s(103f, 790f, 32))
        assertEquals(FlickDecision.Flick, FlickGesture.decide(samples, released = false, config = config))
    }

    @Test
    fun threeSlowSamplesStartAnOrdinaryDrag() {
        val samples = listOf(s(100f, 900f, 0), s(100f, 896f, 16), s(100f, 892f, 32))
        assertEquals(FlickDecision.Drag, FlickGesture.decide(samples, released = false, config = config))
    }

    @Test
    fun threeFastSidewaysSamplesStartAnOrdinaryDrag() {
        val samples = listOf(s(100f, 900f, 0), s(160f, 898f, 16), s(230f, 896f, 32))
        assertEquals(FlickDecision.Drag, FlickGesture.decide(samples, released = false, config = config))
    }

    @Test
    fun twoSlowSamplesBecomeADragOnceTheWaitIsOver() {
        val samples = listOf(s(100f, 900f, 0), s(100f, 895f, 110))
        assertEquals(FlickDecision.Drag, FlickGesture.decide(samples, released = false, config = config))
    }

    @Test
    fun aFlingThatEndsWithTheReleaseIsAFlickEvenWithTwoSamples() {
        val samples = listOf(s(100f, 900f, 0), s(103f, 830f, 16))
        assertEquals(FlickDecision.Flick, FlickGesture.decide(samples, released = true, config = config))
    }

    @Test
    fun aSlowReleaseIsLeftToTheContextMenu() {
        val samples = listOf(s(100f, 900f, 0), s(100f, 898f, 16))
        assertEquals(FlickDecision.Cancel, FlickGesture.decide(samples, released = true, config = config))
    }

    @Test
    fun aFlingDuringADragThatPausesBeforeReleaseIsNotAFlick() {
        val samples = listOf(s(100f, 900f, 0), s(102f, 860f, 16), s(103f, 800f, 32), s(104f, 720f, 48), s(104f, 720f, 400))
        assertFalse(FlickGesture.isUpwardFlick(samples, config))
    }

    @Test
    fun aFlingDuringADragThatReleasesAtSpeedIsAFlick() {
        val samples = listOf(s(100f, 1500f, 0), s(100f, 1400f, 100), s(100f, 1300f, 200), s(101f, 1220f, 216), s(102f, 1130f, 232), s(103f, 1040f, 248))
        assertTrue(FlickGesture.isUpwardFlick(samples, config))
    }
}
