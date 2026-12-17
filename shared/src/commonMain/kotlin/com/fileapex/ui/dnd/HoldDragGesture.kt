package com.fileapex.ui.dnd

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Awaits a stationary long hold via [awaitLongPressOrCancellation] so motionless touches still
 * qualify, then starts drag once the finger moves beyond [dragSlopFactor] * touchSlop while
 * releasing near the original point leaves the gesture to the child context-menu handler.
 * When [onFlick] is set the first movements are judged by [FlickGesture.decide]: a fast upward fling runs [onFlick], anything
 * else becomes the drag a few samples later.
 */
internal fun Modifier.holdAndDragAfterLongPress(
    key: Any?,
    dragSlopFactor: Float = 2.0f,
    onHoldCommitted: () -> Unit = {},
    onFlick: ((Offset, Float) -> Unit)? = null,
    onDragStart: () -> Unit
): Modifier = pointerInput(key, dragSlopFactor, onHoldCommitted, onFlick != null, onDragStart) {
    val flickConfig = FlickGesture.Config(
        minSpeedPxPerSec = 700.dp.toPx(),
        maxSidewaysRatio = 0.6f,
        windowMs = 120L,
        minTravelPx = 12.dp.toPx()
    )
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        onHoldCommitted()
        val dragThreshold = viewConfiguration.touchSlop * dragSlopFactor
        var dragStarted = false
        val samples = ArrayList<FlickGesture.Sample>()
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!change.pressed) {
                val released = samples + FlickGesture.Sample(change.position.x, change.position.y, change.uptimeMillis)
                if (onFlick != null && FlickGesture.decide(released, released = true, config = flickConfig) == FlickDecision.Flick) {
                    val speed = FlickGesture.upwardSpeedPxPerSec(released, flickConfig.windowMs)
                    onFlick(change.position, speed)
                }
                return@awaitEachGesture
            }
            // Consume post-hold motion before ancestor LazyColumn/PullToRefresh turns it into a scroll.
            change.consume()
            val moved = (change.position - down.position).getDistance()
            if (onFlick == null) {
                if (moved > dragThreshold) {
                    dragStarted = true
                    onDragStart()
                    break
                }
                continue
            }
            if (moved > viewConfiguration.touchSlop) {
                samples += FlickGesture.Sample(change.position.x, change.position.y, change.uptimeMillis)
            }
            when (FlickGesture.decide(samples, released = false, config = flickConfig)) {
                FlickDecision.Flick -> {
                    dragStarted = true
                    val speed = FlickGesture.upwardSpeedPxPerSec(samples, flickConfig.windowMs)
                    onFlick(change.position, speed)
                }
                FlickDecision.Drag -> {
                    dragStarted = true
                    onDragStart()
                }
                else -> Unit
            }
            if (dragStarted) break
        }
        if (dragStarted) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) break
            }
        }
    }
}
