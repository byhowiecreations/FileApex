package com.fileapex.ui.dnd

import kotlin.math.PI
import kotlin.math.sin

/**
 * The file chip's motion as a pure function of progress (0 to 1), so every platform draws the same timeline and it can
 * be tested without a screen. [Pose.travel] is how far along the path from start to target the chip is.
 */
object ChipMotion {
    const val LAUNCH_MS = 650
    const val ARRIVAL_MS = 1_500
    const val TOWARD_MS = 1_900
    /** The largest the toward-the-viewer card ever gets, so the screen can size its card to stay within 20% of the display. */
    const val TOWARD_MAX_SCALE = 1.12f

    /** [arc] is how far the path bows sideways at this moment, 0 at both ends and 1 at the widest point. */
    data class Pose(val travel: Float, val scale: Float, val alpha: Float, val rotationDeg: Float, val arc: Float = 0f)

    private const val EMERGE_END = 0.3f
    private const val HOLD_END = 0.45f
    private const val TRAVEL_END = 0.9f
    private const val ARRIVAL_END_SCALE = 0.3f
    private const val LAUNCH_END_SCALE = 0.3f
    private const val LAUNCH_TILT_DEG = 24f
    private const val LAUNCH_FADE_START = 0.85f
    private const val TOWARD_EMERGE_END = 0.15f
    private const val TOWARD_ARRIVE = 0.72f
    private const val TOWARD_SETTLE_END = 0.86f
    private const val TOWARD_START_TILT_DEG = -16f

    /** The sender's chip leaving: lifts off the finger, tilts, shrinks and fades as it climbs. */
    fun launch(progress: Float): Pose {
        val p = progress.coerceIn(0f, 1f)
        val eased = easeIn(p)
        return Pose(
            travel = eased,
            scale = lerp(1f, LAUNCH_END_SCALE, eased),
            alpha = if (p < LAUNCH_FADE_START) 1f else lerp(1f, 0f, (p - LAUNCH_FADE_START) / (1f - LAUNCH_FADE_START)),
            rotationDeg = LAUNCH_TILT_DEG * eased,
            arc = sin(PI.toFloat() * p)
        )
    }

    /** The receiver's chip: pops out at the notch or camera, rests a moment, then drops to its target and fades. */
    fun arrival(progress: Float): Pose {
        val p = progress.coerceIn(0f, 1f)
        return when {
            p < EMERGE_END -> {
                val t = easeOut(p / EMERGE_END)
                Pose(0f, lerp(0.35f, 1f, t), t, 0f)
            }
            p < HOLD_END -> Pose(0f, 1f, 1f, 0f)
            p < TRAVEL_END -> {
                val t = (p - HOLD_END) / (TRAVEL_END - HOLD_END)
                val travel = easeIn(t)
                Pose(travel, lerp(1f, ARRIVAL_END_SCALE, travel), 1f, -10f * travel)
            }
            else -> {
                val t = (p - TRAVEL_END) / (1f - TRAVEL_END)
                Pose(1f, ARRIVAL_END_SCALE, lerp(1f, 0f, t), -10f)
            }
        }
    }

    /**
     * The receiver's card when the destination is not known: slips out at the notch, swoops toward the middle of the
     * screen growing and straightening as if coming at the viewer, settles with a small pop, then grows a little more as
     * it fades.
     */
    fun towardViewer(progress: Float): Pose {
        val p = progress.coerceIn(0f, 1f)
        return when {
            p < TOWARD_EMERGE_END -> {
                val t = easeOut(p / TOWARD_EMERGE_END)
                Pose(0f, lerp(0.2f, 0.35f, t), t, TOWARD_START_TILT_DEG)
            }
            p < TOWARD_ARRIVE -> {
                val t = easeOut((p - TOWARD_EMERGE_END) / (TOWARD_ARRIVE - TOWARD_EMERGE_END))
                Pose(t, lerp(0.35f, 1f, t), 1f, lerp(TOWARD_START_TILT_DEG, 0f, t))
            }
            p < TOWARD_SETTLE_END -> {
                val t = (p - TOWARD_ARRIVE) / (TOWARD_SETTLE_END - TOWARD_ARRIVE)
                Pose(1f, lerp(1f, 1.04f, t), 1f, 0f)
            }
            else -> {
                val t = (p - TOWARD_SETTLE_END) / (1f - TOWARD_SETTLE_END)
                Pose(1f, lerp(1.04f, TOWARD_MAX_SCALE, t), lerp(1f, 0f, t), 0f)
            }
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun easeIn(t: Float) = t * t
    private fun easeOut(t: Float) = 1f - (1f - t) * (1f - t)
}
