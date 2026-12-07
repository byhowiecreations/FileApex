package com.fileapex.ui.notes

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Stable
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The arithmetic of the swipe that uncovers a bubble's action buttons. */
internal object NoteSwipeRevealPolicy {
    private val ACTION_WIDTH = 52.dp

    fun actionCount(hasCopyable: Boolean): Int = (if (hasCopyable) 1 else 0) + 2

    fun actionWidth(hasCopyable: Boolean) = ACTION_WIDTH * actionCount(hasCopyable)

    fun dragTo(current: Float, delta: Float, actionWidthPx: Float): Float = (current + delta).coerceIn(-actionWidthPx, 0f)

    fun opensOnRelease(offset: Float, actionWidthPx: Float): Boolean = offset < -actionWidthPx / 2f
}

/** Horizontal position of one bubble while the user swipes it, and the settle animation after release. */
@Stable
internal class NoteSwipeRevealState(private val scope: CoroutineScope) {
    private val offset = Animatable(0f)
    var actionWidthPx: Float = 0f

    val offsetPx: Float get() = offset.value
    val buttonsVisible: Boolean get() = offset.value < -1f

    suspend fun settle(open: Boolean) {
        offset.animateTo(if (open) -actionWidthPx else 0f)
    }

    fun dragBy(delta: Float) {
        scope.launch { offset.snapTo(NoteSwipeRevealPolicy.dragTo(offset.value, delta, actionWidthPx)) }
    }

    fun release(onRevealedChange: (Boolean) -> Unit) {
        val open = NoteSwipeRevealPolicy.opensOnRelease(offset.value, actionWidthPx)
        onRevealedChange(open)
        scope.launch { settle(open) }
    }
}

@Composable
internal fun rememberNoteSwipeReveal(revealed: Boolean, actionWidthPx: Float): NoteSwipeRevealState {
    val scope = rememberCoroutineScope()
    val state = remember { NoteSwipeRevealState(scope) }
    state.actionWidthPx = actionWidthPx
    LaunchedEffect(revealed, actionWidthPx) { state.settle(revealed) }
    return state
}

internal fun Modifier.noteSwipeOffset(state: NoteSwipeRevealState): Modifier =
    offset { IntOffset(state.offsetPx.roundToInt(), 0) }

@Composable
internal fun Modifier.noteSwipeDrag(state: NoteSwipeRevealState, onRevealedChange: (Boolean) -> Unit): Modifier =
    draggable(
        state = rememberDraggableState { delta -> state.dragBy(delta) },
        orientation = Orientation.Horizontal,
        onDragStopped = { state.release(onRevealedChange) }
    )

/**
 * Desktop: the text of a post is selectable and wins drags in the normal pass, so a swipe that starts over the text never
 * reached [noteSwipeDrag]. This one looks first: a mostly horizontal drag from anywhere on the post swipes it; a vertical
 * one, or one that never gets past the slop, is left alone for text selection and scrolling.
 */
internal fun Modifier.noteSwipeDragOverText(state: NoteSwipeRevealState, onRevealedChange: (Boolean) -> Unit): Modifier =
    pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var travel = Offset.Zero
            var swiping = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val delta = change.positionChange()
                if (!swiping) {
                    travel += delta
                    if (abs(travel.y) > viewConfiguration.touchSlop && abs(travel.y) >= abs(travel.x)) return@awaitEachGesture
                    if (abs(travel.x) > viewConfiguration.touchSlop) {
                        swiping = true
                        state.dragBy(travel.x)
                        change.consume()
                    }
                } else {
                    state.dragBy(delta.x)
                    change.consume()
                }
            }
            if (swiping) state.release(onRevealedChange)
        }
    }
