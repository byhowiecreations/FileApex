package com.fileapex.platform

import kotlin.math.hypot

/**
 * Spots a shake in the pointer path of one file drag: quick strokes back and forth in any direction. Positions are
 * screen points, so Retina and normal screens behave the same. A stroke runs from where the pointer last turned to
 * the furthest point it reached; it turns when it heads back at least [minStrokePoints] from that point at more than
 * 120 degrees to the stroke, so hand jitter, a curved path and a zigzag that keeps heading one way never count.
 * [reversalsNeeded] turns within [windowMs] is a shake. Fires once until [reset].
 */
class DesktopFileDragShakeDetector(
    private val minStrokePoints: Double = 20.0,
    private val windowMs: Long = 750,
    private val reversalsNeeded: Int = 3
) {
    private var anchorX = Double.NaN
    private var anchorY = Double.NaN
    private var tipX = 0.0
    private var tipY = 0.0
    private var dirX = 0.0
    private var dirY = 0.0
    private val reversalTimes = ArrayDeque<Long>()
    private var fired = false

    fun reset() {
        anchorX = Double.NaN
        anchorY = Double.NaN
        dirX = 0.0
        dirY = 0.0
        reversalTimes.clear()
        fired = false
    }

    /** Feeds one pointer position; true exactly once, on the move that completes a shake. */
    fun onMove(x: Double, y: Double, timeMs: Long): Boolean {
        if (fired) return false
        when {
            anchorX.isNaN() -> {
                anchorX = x
                anchorY = y
            }
            dirX == 0.0 && dirY == 0.0 -> if (hypot(x - anchorX, y - anchorY) >= minStrokePoints) {
                tipX = x
                tipY = y
                aimFromAnchor()
            }
            else -> track(x, y, timeMs)
        }
        while (reversalTimes.isNotEmpty() && timeMs - reversalTimes.first() > windowMs) reversalTimes.removeFirst()
        if (reversalTimes.size >= reversalsNeeded) {
            fired = true
            return true
        }
        return false
    }

    private fun track(x: Double, y: Double, timeMs: Long) {
        val backX = x - tipX
        val backY = y - tipY
        val along = backX * dirX + backY * dirY
        if (along >= 0) {
            tipX = x
            tipY = y
            aimFromAnchor()
            return
        }
        val distance = hypot(backX, backY)
        if (distance < minStrokePoints || along / distance > TURN_COSINE) return
        anchorX = tipX
        anchorY = tipY
        tipX = x
        tipY = y
        aimFromAnchor()
        reversalTimes.addLast(timeMs)
    }

    private fun aimFromAnchor() {
        val length = hypot(tipX - anchorX, tipY - anchorY)
        if (length == 0.0) return
        dirX = (tipX - anchorX) / length
        dirY = (tipY - anchorY) / length
    }

    private companion object {
        /** cos(120 degrees): heading back at a wider angle than this to the stroke is a turn. */
        const val TURN_COSINE = -0.5
    }
}
