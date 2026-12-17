package com.fileapex.ui.dnd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipMotionTest {
    @Test
    fun arrivalStartsSmallAndInvisibleAtTheNotchAndEndsGoneAtTheTarget() {
        val start = ChipMotion.arrival(0f)
        val end = ChipMotion.arrival(1f)
        assertEquals(0f, start.travel, 0f)
        assertEquals(0f, start.alpha, 0f)
        assertTrue(start.scale < 0.5f)
        assertEquals(1f, end.travel, 0f)
        assertEquals(0f, end.alpha, 0f)
    }

    @Test
    fun arrivalHoldsAtTheNotchBeforeItTravels() {
        val hold = ChipMotion.arrival(0.35f)
        assertEquals(0f, hold.travel, 0f)
        assertEquals(1f, hold.alpha, 0f)
        assertEquals(1f, hold.scale, 0.01f)
    }

    @Test
    fun arrivalTravelOnlyMovesForwardAndShrinksOnTheWay() {
        var previousTravel = 0f
        var previousScale = 2f
        var p = 0.45f
        while (p <= 0.9f) {
            val pose = ChipMotion.arrival(p)
            assertTrue(pose.travel >= previousTravel)
            assertTrue(pose.scale <= previousScale)
            previousTravel = pose.travel
            previousScale = pose.scale
            p += 0.05f
        }
    }

    @Test
    fun positionsOutsideTheTimelineAreClamped() {
        assertEquals(ChipMotion.arrival(0f), ChipMotion.arrival(-3f))
        assertEquals(ChipMotion.arrival(1f), ChipMotion.arrival(7f))
        assertEquals(ChipMotion.launch(0f), ChipMotion.launch(-1f))
        assertEquals(ChipMotion.launch(1f), ChipMotion.launch(2f))
    }

    @Test
    fun launchStartsAtFullSizeUnderTheFingerAndLeavesTheScreenFadedAndSmall() {
        val start = ChipMotion.launch(0f)
        val end = ChipMotion.launch(1f)
        assertEquals(0f, start.travel, 0f)
        assertEquals(1f, start.alpha, 0f)
        assertEquals(1f, start.scale, 0f)
        assertEquals(1f, end.travel, 0f)
        assertEquals(0f, end.alpha, 0f)
        assertTrue(end.scale < 0.5f)
    }

    @Test
    fun launchTiltsMoreAsItClimbs() {
        assertTrue(ChipMotion.launch(0.5f).rotationDeg > ChipMotion.launch(0.1f).rotationDeg)
        assertTrue(ChipMotion.launch(1f).rotationDeg > ChipMotion.launch(0.5f).rotationDeg)
    }

    @Test
    fun towardViewerStartsSmallAndInvisibleAndEndsFaded() {
        val start = ChipMotion.towardViewer(0f)
        val end = ChipMotion.towardViewer(1f)
        assertEquals(0f, start.travel, 0f)
        assertEquals(0f, start.alpha, 0f)
        assertTrue(start.scale < 0.4f)
        assertEquals(1f, end.travel, 0f)
        assertEquals(0f, end.alpha, 0f)
    }

    @Test
    fun towardViewerGrowsAsItTravelsAndNeverPassesTheMaximumScale() {
        var previousTravel = 0f
        var previousScale = 0f
        var p = 0f
        while (p <= 0.7f) {
            val pose = ChipMotion.towardViewer(p)
            assertTrue(pose.travel >= previousTravel)
            if (p >= 0.15f) assertTrue(pose.scale >= previousScale)
            previousTravel = pose.travel
            if (p >= 0.15f) previousScale = pose.scale
            p += 0.05f
        }
        var q = 0f
        while (q <= 1f) {
            val pose = ChipMotion.towardViewer(q)
            assertTrue(pose.scale <= ChipMotion.TOWARD_MAX_SCALE + 0.0001f)
            assertTrue(pose.alpha in 0f..1f)
            q += 0.01f
        }
    }

    @Test
    fun towardViewerReachesTheCentreAtFullSizeBeforeItFades() {
        val arrived = ChipMotion.towardViewer(0.72f)
        assertEquals(1f, arrived.travel, 0.001f)
        assertEquals(1f, arrived.alpha, 0f)
        assertTrue(arrived.scale >= 0.95f)
    }

    @Test
    fun towardViewerStraightensTheTiltAsItArrives() {
        assertTrue(kotlin.math.abs(ChipMotion.towardViewer(0.1f).rotationDeg) > kotlin.math.abs(ChipMotion.towardViewer(0.72f).rotationDeg))
        assertEquals(0f, ChipMotion.towardViewer(0.72f).rotationDeg, 0.5f)
    }

    @Test
    fun launchArcsSidewaysInTheMiddleAndNotAtTheEnds() {
        assertEquals(0f, ChipMotion.launch(0f).arc, 0.0001f)
        assertEquals(0f, ChipMotion.launch(1f).arc, 0.0001f)
        assertTrue(ChipMotion.launch(0.5f).arc > 0.5f)
    }

    @Test
    fun launchStaysSolidAndLargeUntilItIsNearTheCamera() {
        assertEquals(1f, ChipMotion.launch(0.8f).alpha, 0f)
        assertTrue(ChipMotion.launch(0.5f).scale > 0.7f)
        assertTrue(ChipMotion.launch(0.95f).alpha < 1f)
    }
}
