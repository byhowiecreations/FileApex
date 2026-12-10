package com.fileapex.ui.explorer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Remembers where an item was last pressed, so its context menu opens at that point; a press that was never seen has no point. */
class ContextMenuAnchor {
    private var press: Offset? = null
    private var size = IntSize.Zero

    fun onPress(at: Offset) { press = at }

    fun onSize(newSize: IntSize) { size = newSize }

    /** The last press, inside the item, in the item's own pixels. */
    fun pressPx(): IntOffset? = press?.let {
        IntOffset(it.x.coerceIn(0f, size.width.toFloat()).roundToInt(), it.y.coerceIn(0f, size.height.toFloat()).roundToInt())
    }
}

/** Watches presses of any mouse button or touch without consuming them, so every other gesture on the item works as before. */
fun Modifier.trackContextMenuAnchor(anchor: ContextMenuAnchor): Modifier = this
    .onSizeChanged(anchor::onSize)
    .pointerInput(anchor) {
        awaitEachGesture {
            var event = awaitPointerEvent(PointerEventPass.Initial)
            while (event.changes.none { it.changedToDownIgnoreConsumed() }) event = awaitPointerEvent(PointerEventPass.Initial)
            anchor.onPress(event.changes.first { it.changedToDownIgnoreConsumed() }.position)
        }
    }
