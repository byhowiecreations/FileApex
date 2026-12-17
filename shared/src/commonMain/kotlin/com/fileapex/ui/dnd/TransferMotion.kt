package com.fileapex.ui.dnd

import com.fileapex.data.settings.ArrivalEdge
import com.fileapex.ui.dnd.TransferMotionMath.bell
import com.fileapex.ui.dnd.TransferMotionMath.easeInCubic
import com.fileapex.ui.dnd.TransferMotionMath.easeInOutCubic
import com.fileapex.ui.dnd.TransferMotionMath.easeInQuad
import com.fileapex.ui.dnd.TransferMotionMath.easeOutCubic
import com.fileapex.ui.dnd.TransferMotionMath.lerp
import com.fileapex.ui.dnd.TransferMotionMath.underdampedSpring
import kotlin.math.PI
import kotlin.math.sin

/**
 * Spring and light-field motion timelines as pure functions of normalized progress (0..1),
 * shared across Android and desktop renderers and testable without a display.
 */
object TransferMotion {
    const val LAUNCH_MIN_MS = 440
    const val LAUNCH_MAX_MS = 640
    const val DROP_IN_MS = 1_850
    const val LIGHT_FIELD_MS = 2_050
    const val WARP_DISSOLVE_MS = 2_100
    const val ORBITAL_SLINGSHOT_MS = 2_000
    const val NOTCH_ISLAND_MS = 2_100
    const val NOTCH_TUCK_MS = 1_450
    const val MINIMAL_MS = 1_100
    const val MAX_SCALE = 1.08f

    data class TransferPose(
        val travel: Float,
        val arc: Float,
        val scale: Float,
        val alpha: Float,
        val rotXDeg: Float,
        val rotYDeg: Float,
        val rotZDeg: Float,
        val portalGlow: Float,
        val rippleProgress: Float,
        val sheenProgress: Float,
        val exitTravel: Float = 0f,
        val warpIntensity: Float = 0f,
        val dissolveProgress: Float = 0f,
        val islandExpand: Float = 0f
    )

    private const val SPEED_LOW = 700f
    private const val SPEED_HIGH = 3_200f

    fun launchDurationMs(speedPxPerSec: Float): Int {
        val ratio = ((speedPxPerSec - SPEED_LOW) / (SPEED_HIGH - SPEED_LOW)).coerceIn(0f, 1f)
        return lerp(LAUNCH_MAX_MS.toFloat(), LAUNCH_MIN_MS.toFloat(), ratio).toInt()
    }

    fun launch(progress: Float, reducedMotion: Boolean = false): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p)
        val travel = lerp(p, easeInQuad(p), 0.65f)
        val scale = lerp(1f, 0.24f, easeInQuad(p))
        val alpha = if (p < 0.78f) 1f else lerp(1f, 0f, (p - 0.78f) / 0.22f)
        val rotX = lerp(0f, 38f, easeInQuad(p))
        val rotZ = lerp(0f, 18f, travel)
        val arc = sin(PI.toFloat() * p)
        val portalGlow = bell(p, center = 0.72f, width = 0.26f)
        val ripple = ((p - 0.62f) / 0.38f).coerceIn(0f, 1f)
        return TransferPose(
            travel = travel,
            arc = arc,
            scale = scale,
            alpha = alpha,
            rotXDeg = rotX,
            rotYDeg = 0f,
            rotZDeg = rotZ,
            portalGlow = portalGlow,
            rippleProgress = ripple,
            sheenProgress = 0f
        )
    }

    fun lightFieldArrival(
        progress: Float,
        edge: ArrivalEdge,
        reducedMotion: Boolean = false
    ): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p)

        val emergeEnd = 0.44f
        val holdEnd = 0.68f
        val anticipationEnd = 0.76f
        val portalGlow = bell(p, center = 0.12f, width = 0.22f)
        val ripple = (p / 0.50f).coerceIn(0f, 1f)

        val entryRotX = if (edge == ArrivalEdge.TopNotch) -42f else -10f
        val entryRotY = when (edge) {
            ArrivalEdge.LeftEdge -> 38f
            ArrivalEdge.RightEdge -> -38f
            ArrivalEdge.TopNotch -> 0f
        }
        val entryRotZ = when (edge) {
            ArrivalEdge.LeftEdge -> -10f
            ArrivalEdge.RightEdge -> 10f
            ArrivalEdge.TopNotch -> -12f
        }

        return when {
            p < emergeEnd -> {
                val t = p / emergeEnd
                val spring = underdampedSpring(t, damping = 0.74f, omega = 8.5f)
                val travel = spring.coerceIn(0f, 1.03f)
                val scale = lerp(0.28f, 1f, spring).coerceIn(0.28f, MAX_SCALE)
                val alpha = (p / 0.11f).coerceIn(0f, 1f)
                val settleT = easeOutCubic(t)
                TransferPose(
                    travel = travel,
                    arc = sin(PI.toFloat() * t),
                    scale = scale,
                    alpha = alpha,
                    rotXDeg = lerp(entryRotX, 0f, settleT),
                    rotYDeg = lerp(entryRotY, 0f, settleT),
                    rotZDeg = lerp(entryRotZ, 0f, settleT),
                    portalGlow = portalGlow,
                    rippleProgress = ripple,
                    sheenProgress = ((p - 0.34f) / 0.30f).coerceIn(0f, 1f)
                )
            }
            p < holdEnd -> {
                val t = (p - emergeEnd) / (holdEnd - emergeEnd)
                TransferPose(
                    travel = 1f,
                    arc = 0f,
                    scale = lerp(1f, 1.03f, t),
                    alpha = 1f,
                    rotXDeg = 0f,
                    rotYDeg = 0f,
                    rotZDeg = 0f,
                    portalGlow = portalGlow,
                    rippleProgress = ripple,
                    sheenProgress = ((p - 0.34f) / 0.30f).coerceIn(0f, 1f)
                )
            }
            p < anticipationEnd -> {
                val t = (p - holdEnd) / (anticipationEnd - holdEnd)
                val pull = sin(PI.toFloat() * t)
                TransferPose(
                    travel = 1f,
                    arc = 0f,
                    scale = lerp(1.03f, 0.94f, pull),
                    alpha = 1f,
                    rotXDeg = lerp(0f, 8f, t),
                    rotYDeg = lerp(0f, -10f, pull),
                    rotZDeg = lerp(0f, 8f, pull),
                    portalGlow = 0f,
                    rippleProgress = 1f,
                    sheenProgress = 1f,
                    exitTravel = -0.055f * pull,
                    warpIntensity = 0.42f * t
                )
            }
            else -> {
                val t = (p - anticipationEnd) / (1f - anticipationEnd)
                val warp = lerp(easeInQuad(t), easeInCubic(t), 0.45f)
                val fade = if (t < 0.72f) 1f else lerp(1f, 0f, (t - 0.72f) / 0.28f)
                TransferPose(
                    travel = 1f,
                    arc = 0f,
                    scale = lerp(0.95f, 0.42f, warp),
                    alpha = fade.coerceIn(0f, 1f),
                    rotXDeg = lerp(8f, -18f, easeOutCubic(t)),
                    rotYDeg = lerp(0f, 26f, easeOutCubic(t)),
                    rotZDeg = lerp(4f, -24f, easeOutCubic(t)),
                    portalGlow = 0f,
                    rippleProgress = 1f,
                    sheenProgress = 1f,
                    exitTravel = warp,
                    warpIntensity = (0.42f + 0.58f * sin(PI.toFloat() * (t * 0.78f).coerceAtMost(1f))).coerceIn(0f, 1f) * fade
                )
            }
        }
    }

    fun notchTuckArrival(
        progress: Float,
        edge: ArrivalEdge,
        reducedMotion: Boolean = false
    ): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p)

        val glideEnd = 0.72f
        val bankDeg = when (edge) {
            ArrivalEdge.LeftEdge -> 14f
            ArrivalEdge.RightEdge -> -14f
            ArrivalEdge.TopNotch -> -8f
        }
        val portalGlow = bell(p, center = 0.76f, width = 0.20f)
        val ripple = ((p - 0.68f) / 0.32f).coerceIn(0f, 1f)

        return if (p < glideEnd) {
            val t = p / glideEnd
            val travel = easeInOutCubic(t)
            val scale = lerp(0.95f, 0.24f, easeInQuad(t))
            val alpha = (p / 0.12f).coerceIn(0f, 1f)
            TransferPose(
                travel = travel,
                arc = sin(PI.toFloat() * t),
                scale = scale,
                alpha = alpha,
                rotXDeg = lerp(0f, 22f, travel),
                rotYDeg = 0f,
                rotZDeg = bankDeg * sin(PI.toFloat() * t),
                portalGlow = portalGlow,
                rippleProgress = ripple,
                sheenProgress = (t * 1.4f).coerceIn(0f, 1f)
            )
        } else {
            val t = (p - glideEnd) / (1f - glideEnd)
            TransferPose(
                travel = 1f,
                arc = 0f,
                scale = lerp(0.24f, 0.12f, t),
                alpha = lerp(0.85f, 0f, easeOutCubic(t)),
                rotXDeg = 22f,
                rotYDeg = 0f,
                rotZDeg = 0f,
                portalGlow = portalGlow,
                rippleProgress = ripple,
                sheenProgress = 1f
            )
        }
    }

    /** Classic notch drop: emerges with light-field bloom, zooms to viewer, holds, then fades in place. */
    fun dropInArrival(
        progress: Float,
        edge: ArrivalEdge,
        reducedMotion: Boolean = false
    ): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p)
        val emergeEnd = 0.48f
        val holdEnd = 0.78f
        val portalGlow = bell(p, center = 0.14f, width = 0.24f)
        val ripple = (p / 0.52f).coerceIn(0f, 1f)
        val entryRotX = if (edge == ArrivalEdge.TopNotch) -42f else -10f
        val entryRotY = when (edge) {
            ArrivalEdge.LeftEdge -> 38f
            ArrivalEdge.RightEdge -> -38f
            ArrivalEdge.TopNotch -> 0f
        }
        return when {
            p < emergeEnd -> {
                val t = p / emergeEnd
                val spring = underdampedSpring(t, damping = 0.74f, omega = 8.5f)
                val settleT = easeOutCubic(t)
                TransferPose(
                    travel = spring.coerceIn(0f, 1.03f),
                    arc = sin(PI.toFloat() * t),
                    scale = lerp(0.28f, 1f, spring).coerceIn(0.28f, MAX_SCALE),
                    alpha = (p / 0.12f).coerceIn(0f, 1f),
                    rotXDeg = lerp(entryRotX, 0f, settleT),
                    rotYDeg = lerp(entryRotY, 0f, settleT),
                    rotZDeg = lerp(-10f, 0f, settleT),
                    portalGlow = portalGlow,
                    rippleProgress = ripple,
                    sheenProgress = ((p - 0.34f) / 0.32f).coerceIn(0f, 1f)
                )
            }
            p < holdEnd -> {
                val t = (p - emergeEnd) / (holdEnd - emergeEnd)
                TransferPose(
                    travel = 1f, arc = 0f, scale = lerp(1f, 1.02f, t), alpha = 1f,
                    rotXDeg = 0f, rotYDeg = 0f, rotZDeg = 0f,
                    portalGlow = portalGlow, rippleProgress = ripple,
                    sheenProgress = ((p - 0.34f) / 0.32f).coerceIn(0f, 1f)
                )
            }
            else -> {
                val t = (p - holdEnd) / (1f - holdEnd)
                val fade = easeInQuad(t)
                TransferPose(
                    travel = 1f, arc = 0f, scale = lerp(1.02f, MAX_SCALE, fade), alpha = lerp(1f, 0f, fade),
                    rotXDeg = lerp(0f, 5f, fade), rotYDeg = 0f, rotZDeg = 0f,
                    portalGlow = 0f, rippleProgress = 1f, sheenProgress = 1f
                )
            }
        }
    }

    /** Drops in, zooms to viewer, then breaks into rising luminous light-field sparks in place. */
    fun warpDissolveArrival(
        progress: Float,
        edge: ArrivalEdge,
        reducedMotion: Boolean = false
    ): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p)
        val dissolveStart = 0.64f
        if (p < dissolveStart) {
            return dropInArrival(p / dissolveStart * 0.72f, edge, reducedMotion = false)
        }
        val t = ((p - dissolveStart) / (1f - dissolveStart)).coerceIn(0f, 1f)
        val cardFade = (1f - easeInQuad((t / 0.68f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
        return TransferPose(
            travel = 1f,
            arc = 0f,
            scale = lerp(1.02f, 1.06f, t),
            alpha = cardFade,
            rotXDeg = 0f,
            rotYDeg = 0f,
            rotZDeg = 0f,
            portalGlow = 0f,
            rippleProgress = 1f,
            sheenProgress = 1f,
            dissolveProgress = t
        )
    }

    /** Gravitational slingshot: spirals in on a wide kinetic orbit with a 3D spin, locks with a ring pulse, then whips out the opposite side. */
    fun orbitalSlingshotArrival(
        progress: Float,
        edge: ArrivalEdge,
        reducedMotion: Boolean = false
    ): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p)
        val emergeEnd = 0.46f
        val holdEnd = 0.68f
        val whipStart = 0.74f
        val portalGlow = bell(p, center = 0.12f, width = 0.22f)
        val ripple = (p / 0.48f).coerceIn(0f, 1f)
        return when {
            p < emergeEnd -> {
                val t = p / emergeEnd
                val eased = easeOutCubic(t)
                TransferPose(
                    travel = eased,
                    arc = sin(PI.toFloat() * t) * 1.85f,
                    scale = lerp(0.26f, 1.04f, eased).coerceAtMost(MAX_SCALE),
                    alpha = (p / 0.08f).coerceIn(0f, 1f),
                    rotXDeg = lerp(-26f, 0f, eased),
                    rotYDeg = lerp(-360f, 0f, easeOutCubic(t)),
                    rotZDeg = lerp(-28f, 0f, eased),
                    portalGlow = portalGlow,
                    rippleProgress = ripple,
                    sheenProgress = ((p - 0.36f) / 0.28f).coerceIn(0f, 1f),
                    warpIntensity = (0.55f * (1f - t)).coerceIn(0f, 1f)
                )
            }
            p < holdEnd -> {
                val t = (p - emergeEnd) / (holdEnd - emergeEnd)
                TransferPose(
                    travel = 1f, arc = 0f, scale = lerp(1.04f, 1f, t), alpha = 1f,
                    rotXDeg = 0f, rotYDeg = 0f, rotZDeg = 0f,
                    portalGlow = portalGlow, rippleProgress = ripple,
                    sheenProgress = ((p - 0.36f) / 0.28f).coerceIn(0f, 1f)
                )
            }
            p < whipStart -> {
                val t = (p - holdEnd) / (whipStart - holdEnd)
                val dip = sin(PI.toFloat() * t)
                TransferPose(
                    travel = 1f,
                    arc = 0f,
                    scale = lerp(1f, 0.92f, dip),
                    alpha = 1f,
                    rotXDeg = lerp(0f, 14f, dip),
                    rotYDeg = lerp(0f, -22f, dip),
                    rotZDeg = lerp(0f, 16f, dip),
                    portalGlow = 0f,
                    rippleProgress = 1f,
                    sheenProgress = 1f,
                    exitTravel = -0.07f * dip,
                    warpIntensity = 0.45f * t
                )
            }
            else -> {
                val t = (p - whipStart) / (1f - whipStart)
                val out = lerp(easeInQuad(t), easeInCubic(t), 0.5f)
                val fade = if (t < 0.76f) 1f else lerp(1f, 0f, (t - 0.76f) / 0.24f)
                TransferPose(
                    travel = 1f,
                    arc = sin(PI.toFloat() * t) * 1.5f,
                    scale = lerp(0.96f, 0.38f, out),
                    alpha = fade.coerceIn(0f, 1f),
                    rotXDeg = lerp(12f, -22f, out),
                    rotYDeg = lerp(0f, 220f, out),
                    rotZDeg = lerp(12f, -30f, easeOutCubic(t)),
                    portalGlow = 0f,
                    rippleProgress = 1f,
                    sheenProgress = 1f,
                    exitTravel = out,
                    warpIntensity = (0.55f + 0.45f * sin(PI.toFloat() * (t * 0.8f).coerceAtMost(1f))).coerceIn(0f, 1f) * fade
                )
            }
        }
    }

    /** Smooth solid card: slides down from the top notch, holds completely still, then slides back up. */
    fun notchIslandArrival(progress: Float, reducedMotion: Boolean = false): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p).copy(islandExpand = 1f)
        val openEnd = 0.22f
        val holdEnd = 0.78f
        return when {
            p < openEnd -> {
                val t = easeOutCubic(p / openEnd)
                TransferPose(
                    travel = 0f, arc = 0f, scale = 1f, alpha = if (p > 0.005f) 1f else 0f,
                    rotXDeg = 0f, rotYDeg = 0f, rotZDeg = 0f,
                    portalGlow = 0f, rippleProgress = 0f, sheenProgress = 0f,
                    islandExpand = t
                )
            }
            p < holdEnd -> TransferPose(
                travel = 0f, arc = 0f, scale = 1f, alpha = 1f,
                rotXDeg = 0f, rotYDeg = 0f, rotZDeg = 0f,
                portalGlow = 0f, rippleProgress = 0f, sheenProgress = 0f,
                islandExpand = 1f
            )
            else -> {
                val t = 1f - easeInCubic((p - holdEnd) / (1f - holdEnd))
                TransferPose(
                    travel = 0f, arc = 0f, scale = 1f, alpha = if (t > 0.01f) 1f else 0f,
                    rotXDeg = 0f, rotYDeg = 0f, rotZDeg = 0f,
                    portalGlow = 0f, rippleProgress = 0f, sheenProgress = 0f,
                    islandExpand = t.coerceIn(0f, 1f)
                )
            }
        }
    }

    fun minimalArrival(progress: Float, reducedMotion: Boolean = false): TransferPose {
        val p = progress.coerceIn(0f, 1f)
        if (reducedMotion) return reducedFade(p)
        val alpha = when {
            p < 0.16f -> easeOutCubic(p / 0.16f)
            p < 0.78f -> 1f
            else -> lerp(1f, 0f, easeInQuad((p - 0.78f) / 0.22f))
        }
        val travel = easeOutCubic((p / 0.32f).coerceIn(0f, 1f))
        return TransferPose(
            travel = travel,
            arc = 0f,
            scale = lerp(0.92f, 1f, travel),
            alpha = alpha,
            rotXDeg = 0f,
            rotYDeg = 0f,
            rotZDeg = 0f,
            portalGlow = 0f,
            rippleProgress = 0f,
            sheenProgress = 0f
        )
    }

    private fun reducedFade(p: Float): TransferPose {
        val alpha = when {
            p < 0.15f -> p / 0.15f
            p < 0.80f -> 1f
            else -> lerp(1f, 0f, (p - 0.80f) / 0.20f)
        }
        return TransferPose(
            travel = 0f,
            arc = 0f,
            scale = 1f,
            alpha = alpha.coerceIn(0f, 1f),
            rotXDeg = 0f,
            rotYDeg = 0f,
            rotZDeg = 0f,
            portalGlow = 0f,
            rippleProgress = 0f,
            sheenProgress = 0f
        )
    }
}
