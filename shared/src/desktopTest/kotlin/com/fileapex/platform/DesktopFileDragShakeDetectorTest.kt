package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopFileDragShakeDetectorTest {

    private data class Pt(val x: Double, val y: Double, val t: Long)

    /** Points every 8 ms (a 125 Hz mouse) along straight strokes between the given corners. */
    private fun path(startT: Long, strokeMs: Long, vararg corners: Pair<Double, Double>): List<Pt> {
        val out = mutableListOf(Pt(corners[0].first, corners[0].second, startT))
        var t = startT
        for (i in 1 until corners.size) {
            val (x0, y0) = corners[i - 1]
            val (x1, y1) = corners[i]
            val steps = (strokeMs / 8).coerceAtLeast(1)
            for (s in 1..steps) {
                val f = s.toDouble() / steps
                t += 8
                out += Pt(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, t)
            }
        }
        return out
    }

    private fun firesOn(points: List<Pt>, detector: DesktopFileDragShakeDetector = DesktopFileDragShakeDetector()): Boolean =
        points.any { detector.onMove(it.x, it.y, it.t) }

    @Test
    fun aQuickLeftRightLeftRightShakeFires() {
        val shake = path(0, 96, 500.0 to 300.0, 440.0 to 302.0, 500.0 to 298.0, 440.0 to 303.0, 500.0 to 300.0)
        assertTrue(firesOn(shake))
    }

    @Test
    fun aStraightDragTowardAFolderNeverFires() {
        val straight = path(0, 600, 100.0 to 100.0, 900.0 to 500.0)
        assertFalse(firesOn(straight))
    }

    @Test
    fun handJitterSmallerThanAStrokeNeverFires() {
        val corners = (0 until 30).map { i -> (400.0 + if (i % 2 == 0) 0.0 else 10.0) to 300.0 }.toTypedArray()
        assertFalse(firesOn(path(0, 24, *corners)))
    }

    @Test
    fun slowBackAndForthWhileAimingDoesNotFire() {
        val slow = path(0, 400, 500.0 to 300.0, 440.0 to 300.0, 500.0 to 300.0, 440.0 to 300.0, 500.0 to 300.0)
        assertFalse(firesOn(slow))
    }

    @Test
    fun anUpDownShakeFires() {
        val vertical = path(0, 96, 500.0 to 300.0, 502.0 to 240.0, 498.0 to 300.0, 503.0 to 240.0, 500.0 to 300.0)
        assertTrue(firesOn(vertical))
    }

    @Test
    fun aDiagonalShakeFires() {
        val diagonal = path(0, 110, 500.0 to 300.0, 460.0 to 260.0, 502.0 to 298.0, 458.0 to 262.0, 500.0 to 300.0)
        assertTrue(firesOn(diagonal))
    }

    @Test
    fun aLooseShakeWhoseStrokesWanderInAngleFires() {
        val loose = path(0, 120, 500.0 to 300.0, 450.0 to 270.0, 505.0 to 310.0, 455.0 to 285.0, 500.0 to 320.0)
        assertTrue(firesOn(loose))
    }

    @Test
    fun aCurvedPathTowardAFolderNeverFires() {
        val arc = (0..60).map { i ->
            val a = Math.PI * i / 60
            Pt(500 + 300 * kotlin.math.cos(a), 300 - 150 * kotlin.math.sin(a), i * 10L)
        }
        assertFalse(firesOn(arc))
    }

    @Test
    fun aZigzagThatMovesMoreDownThanAcrossDoesNotFire() {
        val zigzag = path(0, 96, 500.0 to 100.0, 470.0 to 160.0, 500.0 to 220.0, 470.0 to 280.0, 500.0 to 340.0)
        assertFalse(firesOn(zigzag))
    }

    @Test
    fun itFiresOncePerDragAndAgainAfterAReset() {
        val detector = DesktopFileDragShakeDetector()
        val shake = path(0, 96, 500.0 to 300.0, 440.0 to 300.0, 500.0 to 300.0, 440.0 to 300.0, 500.0 to 300.0)
        val more = path(shake.last().t + 8, 96, 500.0 to 300.0, 440.0 to 300.0, 500.0 to 300.0, 440.0 to 300.0, 500.0 to 300.0)
        assertEquals(1, (shake + more).count { detector.onMove(it.x, it.y, it.t) })
        detector.reset()
        assertTrue(firesOn(more.map { it.copy(t = it.t + 5_000) }, detector))
    }

    @Test
    fun aRelaxedShakeOfAboutThreeStrokesASecondFires() {
        val relaxed = path(0, 300, 500.0 to 300.0, 430.0 to 306.0, 500.0 to 296.0, 430.0 to 304.0, 500.0 to 300.0)
        assertTrue(firesOn(relaxed))
    }

    @Test
    fun aSmallQuickShakeFires() {
        val small = path(0, 80, 500.0 to 300.0, 478.0 to 300.0, 500.0 to 301.0, 478.0 to 299.0, 500.0 to 300.0)
        assertTrue(firesOn(small))
    }

    @Test
    fun aShakeThatDriftsDownwardStillFires() {
        val drifting = path(0, 120, 500.0 to 300.0, 440.0 to 320.0, 500.0 to 340.0, 440.0 to 360.0, 500.0 to 380.0)
        assertTrue(firesOn(drifting))
    }
}
