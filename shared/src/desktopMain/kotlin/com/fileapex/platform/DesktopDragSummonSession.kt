package com.fileapex.platform

import com.fileapex.data.settings.DropFilesDragMode
import kotlin.math.hypot

/**
 * One file drag, from the moment the system says files are being dragged until the button is released.
 * Says when the Drop Files box should open under the pointer: at most once, by the person's chosen [mode].
 * With a wait, an instant drag opens only after the pointer has rested that long, so a folder right under where the
 * box would appear can still take the drop. Drag events and the wait timer arrive on different threads, so every
 * decision is synchronized. All times are from one monotonic clock.
 */
class DesktopDragSummonSession(
    private val mode: DropFilesDragMode,
    private val showDelayMs: Int
) {
    private val shake = DesktopFileDragShakeDetector()
    private var restX = 0.0
    private var restY = 0.0
    private var restSinceMs = 0L
    private var begun = false
    private var opened = false

    private val waitsForRest get() = begun && mode == DropFilesDragMode.Instantly && showDelayMs > 0

    @Synchronized
    fun onStart(x: Double, y: Double, timeMs: Long, shiftHeld: Boolean): Boolean {
        begun = true
        rest(x, y, timeMs)
        shake.onMove(x, y, timeMs)
        return decide(timeMs, shiftHeld, shaken = false)
    }

    @Synchronized
    fun onMove(x: Double, y: Double, timeMs: Long, shiftHeld: Boolean): Boolean {
        if (hypot(x - restX, y - restY) > STILL_POINTS) rest(x, y, timeMs)
        val shaken = mode == DropFilesDragMode.OnShake && shake.onMove(x, y, timeMs)
        return decide(timeMs, shiftHeld, shaken)
    }

    /** How long until the box should open if the pointer stays put, or null when no timer is needed. */
    @Synchronized
    fun msUntilOpen(nowMs: Long): Long? =
        if (!waitsForRest || opened) null else (restSinceMs + showDelayMs - nowMs).coerceAtLeast(0)

    /** The wait timer ran out: opens if the pointer has rested long enough, even though a still pointer sends no events. */
    @Synchronized
    fun onWaitElapsed(nowMs: Long): Boolean {
        if (!waitsForRest || opened || nowMs - restSinceMs < showDelayMs) return false
        opened = true
        return true
    }

    private fun rest(x: Double, y: Double, timeMs: Long) {
        restX = x
        restY = y
        restSinceMs = timeMs
    }

    private fun decide(timeMs: Long, shiftHeld: Boolean, shaken: Boolean): Boolean {
        if (opened) return false
        val open = when (mode) {
            DropFilesDragMode.Off -> false
            DropFilesDragMode.Instantly -> timeMs - restSinceMs >= showDelayMs
            DropFilesDragMode.OnShake -> shaken
            DropFilesDragMode.WithShift -> shiftHeld
        }
        if (open) opened = true
        return open
    }

    private companion object {
        /** Hand jitter smaller than this, in screen points, still counts as resting. */
        const val STILL_POINTS = 4.0
    }
}
