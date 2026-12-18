package com.fileapex.ui.kinetic

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.hypot

internal sealed interface KineticGuide {
    data class Vertical(val x: Float) : KineticGuide
    data class Horizontal(val y: Float) : KineticGuide
    data class Ring(val radius: Float) : KineticGuide
}

internal data class KineticSnapResult(val position: Offset, val guides: List<KineticGuide>)

/** Pulls a dragged node onto the hub's centre lines, another node's row, column or ring, or its mirror across the hub. */
internal object KineticSnap {
    fun snap(raw: Offset, hub: Offset, others: List<Offset>, thresholdPx: Float): KineticSnapResult {
        if (thresholdPx <= 0f) return KineticSnapResult(raw, emptyList())
        val xTargets = buildList {
            add(hub.x)
            others.forEach { add(it.x); add(2f * hub.x - it.x) }
        }
        val yTargets = buildList {
            add(hub.y)
            others.forEach { add(it.y); add(2f * hub.y - it.y) }
        }
        val snappedX = nearest(raw.x, xTargets, thresholdPx)
        val snappedY = nearest(raw.y, yTargets, thresholdPx)
        val guides = mutableListOf<KineticGuide>()
        snappedX?.let { guides += KineticGuide.Vertical(it) }
        snappedY?.let { guides += KineticGuide.Horizontal(it) }
        if (snappedX != null || snappedY != null) {
            return KineticSnapResult(Offset(snappedX ?: raw.x, snappedY ?: raw.y), guides)
        }
        val distance = hypot(raw.x - hub.x, raw.y - hub.y)
        val ring = nearest(distance, others.map { hypot(it.x - hub.x, it.y - hub.y) }, thresholdPx)
        if (ring == null || distance <= 0f) return KineticSnapResult(raw, emptyList())
        val scale = ring / distance
        return KineticSnapResult(
            Offset(hub.x + (raw.x - hub.x) * scale, hub.y + (raw.y - hub.y) * scale),
            listOf(KineticGuide.Ring(ring))
        )
    }

    private fun nearest(value: Float, targets: List<Float>, threshold: Float): Float? =
        targets.filter { abs(it - value) <= threshold }.minByOrNull { abs(it - value) }
}
