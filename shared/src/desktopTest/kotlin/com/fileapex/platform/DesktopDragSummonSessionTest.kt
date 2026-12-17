package com.fileapex.platform

import com.fileapex.data.settings.DropFilesDragMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopDragSummonSessionTest {

    private fun session(mode: DropFilesDragMode, delayMs: Int = 0) = DesktopDragSummonSession(mode, delayMs)

    @Test
    fun offNeverOpensTheBox() {
        val s = session(DropFilesDragMode.Off)
        assertFalse(s.onStart(0.0, 0.0, 0, shiftHeld = true))
        assertFalse((1..100).any { s.onMove(it * 10.0, 0.0, it * 8L, shiftHeld = true) })
    }

    @Test
    fun instantlyWithNoWaitOpensAsTheFileDragStarts() {
        assertTrue(session(DropFilesDragMode.Instantly).onStart(10.0, 10.0, 1_000, shiftHeld = false))
    }

    @Test
    fun instantlyWithAWaitOpensOnlyOnceThePointerHasRestedThatLong() {
        val s = session(DropFilesDragMode.Instantly, delayMs = 500)
        assertFalse(s.onStart(0.0, 0.0, 0, shiftHeld = false))
        assertFalse("still moving after the wait", (1..200).any { s.onMove(it * 3.0, 0.0, it * 8L, shiftHeld = false) })
        val restAt = 1_600L
        assertFalse(s.onMove(601.0, 0.0, restAt, shiftHeld = false))
        assertFalse("hand jitter while resting", s.onMove(603.0, 2.0, restAt + 300, shiftHeld = false))
        assertTrue(s.onMove(600.0, 1.0, restAt + 500, shiftHeld = false))
    }

    @Test
    fun aDragThatEndsBeforeTheWaitNeverOpensTheBox() {
        val s = session(DropFilesDragMode.Instantly, delayMs = 3_000)
        assertFalse(s.onStart(0.0, 0.0, 0, shiftHeld = false))
        assertFalse((1..200).any { s.onMove(it.toDouble(), 0.0, it * 8L, shiftHeld = false) })
    }

    @Test
    fun onShakeOpensOnAShakeAndNotOnAStraightDrag() {
        val straight = session(DropFilesDragMode.OnShake)
        straight.onStart(0.0, 0.0, 0, shiftHeld = false)
        assertFalse((1..80).any { straight.onMove(it * 10.0, it * 4.0, it * 8L, shiftHeld = false) })

        val shaken = session(DropFilesDragMode.OnShake)
        shaken.onStart(500.0, 300.0, 0, shiftHeld = false)
        var t = 0L
        var fired = false
        for (target in listOf(440.0, 500.0, 440.0, 500.0)) {
            val from = if (target == 440.0) 500.0 else 440.0
            for (s in 1..12) {
                t += 8
                fired = fired or shaken.onMove(from + (target - from) * s / 12.0, 300.0, t, shiftHeld = false)
            }
        }
        assertTrue(fired)
    }

    @Test
    fun withShiftOpensTheMomentShiftIsHeldDuringTheDrag() {
        val s = session(DropFilesDragMode.WithShift)
        assertFalse(s.onStart(0.0, 0.0, 0, shiftHeld = false))
        assertFalse(s.onMove(10.0, 0.0, 8, shiftHeld = false))
        assertTrue(s.onMove(20.0, 0.0, 16, shiftHeld = true))
    }

    @Test
    fun theBoxIsOpenedAtMostOncePerDrag() {
        val s = session(DropFilesDragMode.WithShift)
        val opens = listOf(s.onStart(0.0, 0.0, 0, shiftHeld = true)) + (1..20).map { s.onMove(it.toDouble(), 0.0, it * 8L, shiftHeld = true) }
        assertEquals(1, opens.count { it })
    }

    @Test
    fun aDragHeldStillOpensTheBoxWhenTheWaitRunsOut() {
        val s = session(DropFilesDragMode.Instantly, delayMs = 500)
        assertFalse(s.onStart(10.0, 10.0, 1_000, shiftHeld = false))
        assertEquals(500L, s.msUntilOpen(1_000))
        assertFalse(s.onWaitElapsed(1_300))
        assertTrue(s.onWaitElapsed(1_500))
        assertFalse("opens once", s.onWaitElapsed(1_600))
        assertFalse(s.onMove(400.0, 10.0, 2_000, shiftHeld = false))
        assertEquals("no timer once open", null, s.msUntilOpen(2_000))
    }

    @Test
    fun movingAgainStartsTheWaitOver() {
        val s = session(DropFilesDragMode.Instantly, delayMs = 500)
        s.onStart(0.0, 0.0, 0, shiftHeld = false)
        s.onMove(80.0, 40.0, 400, shiftHeld = false)
        assertEquals(500L, s.msUntilOpen(400))
        assertFalse("the folder under the pointer stays reachable", s.onWaitElapsed(600))
        assertEquals(300L, s.msUntilOpen(600))
        assertTrue(s.onWaitElapsed(900))
    }

    @Test
    fun onlyAWaitingInstantDragNeedsTheTimer() {
        assertEquals(null, session(DropFilesDragMode.Instantly).also { it.onStart(0.0, 0.0, 0, false) }.msUntilOpen(0))
        assertEquals(null, session(DropFilesDragMode.OnShake, 500).also { it.onStart(0.0, 0.0, 0, false) }.msUntilOpen(0))
        assertFalse(session(DropFilesDragMode.WithShift, 500).also { it.onStart(0.0, 0.0, 0, false) }.onWaitElapsed(10_000))
    }

    @Test
    fun theWaitTimerDoesNothingBeforeTheDragsFirstPoint() {
        val s = session(DropFilesDragMode.Instantly, delayMs = 500)
        assertEquals(null, s.msUntilOpen(1_000_000))
        assertFalse(s.onWaitElapsed(1_000_000))
        assertFalse(s.onStart(0.0, 0.0, 1_000_000, shiftHeld = false))
        assertEquals(500L, s.msUntilOpen(1_000_000))
    }
}
