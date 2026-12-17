package com.fileapex.ui.dnd

import kotlin.math.abs

enum class FlickDecision { Undecided, Flick, Drag, Cancel }

/** Decides whether a held file was flung up the screen. Pure maths on pointer samples so it is testable without a screen. */
object FlickGesture {
    data class Sample(val x: Float, val y: Float, val timeMs: Long)

    data class Config(
        val minSpeedPxPerSec: Float,
        val maxSidewaysRatio: Float,
        val windowMs: Long,
        val minTravelPx: Float
    )

    /** Measured upward speed in px/s over the trailing [windowMs], or 0 when not moving upward. */
    fun upwardSpeedPxPerSec(samples: List<Sample>, windowMs: Long): Float {
        val last = samples.lastOrNull() ?: return 0f
        val window = samples.filter { last.timeMs - it.timeMs <= windowMs }
        val first = window.firstOrNull() ?: return 0f
        val elapsedMs = last.timeMs - first.timeMs
        if (window.size < 2 || elapsedMs <= 0L) return 0f
        val up = first.y - last.y
        return if (up > 0f) up / elapsedMs * 1000f else 0f
    }

    /** True when, over the last [Config.windowMs], the pointer moved up fast enough, far enough and mostly straight. */
    fun isUpwardFlick(samples: List<Sample>, config: Config): Boolean {
        val last = samples.lastOrNull() ?: return false
        val window = samples.filter { last.timeMs - it.timeMs <= config.windowMs }
        val first = window.firstOrNull() ?: return false
        val elapsedMs = last.timeMs - first.timeMs
        if (window.size < 2 || elapsedMs <= 0L) return false
        val up = first.y - last.y
        val sideways = abs(last.x - first.x)
        return up >= config.minTravelPx &&
            sideways <= up * config.maxSidewaysRatio &&
            up / elapsedMs * 1000f >= config.minSpeedPxPerSec
    }

    private const val SAMPLES_TO_DECIDE = 3
    private const val WAIT_BEFORE_DRAG_MS = 100L

    /**
     * What a held file's first movements mean. A fling is a flick as soon as it shows; anything else waits for a few
     * samples or [WAIT_BEFORE_DRAG_MS] and then becomes the ordinary drag; letting go slowly is left to the context menu.
     */
    fun decide(samples: List<Sample>, released: Boolean, config: Config): FlickDecision = when {
        isUpwardFlick(samples, config) -> FlickDecision.Flick
        released -> FlickDecision.Cancel
        samples.size >= SAMPLES_TO_DECIDE || (samples.size >= 2 && samples.last().timeMs - samples.first().timeMs >= WAIT_BEFORE_DRAG_MS) -> FlickDecision.Drag
        else -> FlickDecision.Undecided
    }

    fun inTopZone(y: Float, zoneHeightPx: Float): Boolean = y >= 0f && y <= zoneHeightPx
}
