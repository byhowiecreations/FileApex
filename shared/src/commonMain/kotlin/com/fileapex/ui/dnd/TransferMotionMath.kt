package com.fileapex.ui.dnd

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

internal object TransferMotionMath {
    fun underdampedSpring(t: Float, damping: Float, omega: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        val wd = omega * sqrt(1f - damping * damping)
        val decay = exp((-damping * omega * t).toDouble()).toFloat()
        val raw = 1f - decay * (cos((wd * t).toDouble()).toFloat() + (damping * omega / wd) * sin((wd * t).toDouble()).toFloat())
        val endDecay = exp((-damping * omega).toDouble()).toFloat()
        val endRaw = 1f - endDecay * (cos(wd.toDouble()).toFloat() + (damping * omega / wd) * sin(wd.toDouble()).toFloat())
        return if (endRaw != 0f) raw / endRaw else raw
    }

    fun bell(p: Float, center: Float, width: Float): Float {
        val d = (p - center) / width
        if (d <= -1f || d >= 1f) return 0f
        val c = cos(d * PI.toFloat() * 0.5f)
        return (c * c).coerceIn(0f, 1f)
    }

    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun easeInQuad(t: Float) = t * t
    fun easeInCubic(t: Float) = t * t * t
    fun easeInQuart(t: Float) = t * t * t * t
    fun easeOutCubic(t: Float): Float {
        val u = 1f - t
        return 1f - u * u * u
    }

    fun easeInOutCubic(t: Float): Float =
        if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f
}
