package com.fileapex.ui.dnd

import android.app.Activity
import android.content.ClipDescription
import android.content.ContextWrapper
import android.view.DragEvent
import android.view.View
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView

private const val TRANSFER_CLIP_LABEL = "fileapex-transfer"

/**
 * The target and the start check are remembered so the modifier is equal on every recomposition. A new target object
 * per recomposition makes Compose rebuild the drop node, and the drag already running then loses it: no hover, no
 * drop and no end event, so the drop falls through to the folder under the finger.
 */
@OptIn(ExperimentalFoundationApi::class)
actual fun Modifier.flickTopZoneTarget(
    onActiveChange: (Boolean) -> Unit,
    onHoverChange: (Boolean) -> Unit,
    onDrop: (link: String, position: Offset) -> Boolean
): Modifier = composed {
    val currentActive by rememberUpdatedState(onActiveChange)
    val currentHover by rememberUpdatedState(onHoverChange)
    val currentDrop by rememberUpdatedState(onDrop)
    val shouldStart = remember {
        { event: DragAndDropEvent ->
            val description = event.toAndroidDragEvent().clipDescription
            description?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true && description.label == TRANSFER_CLIP_LABEL
        }
    }
    val view = LocalView.current
    val target = remember(view) {
        object : DragAndDropTarget {
            private val topEdge = TopEdgeRelease()

            override fun onStarted(event: DragAndDropEvent) {
                currentActive(true)
            }

            override fun onEntered(event: DragAndDropEvent) {
                topEdge.entered()
                topEdge.moved(event.position())
                currentHover(true)
            }

            override fun onMoved(event: DragAndDropEvent) = topEdge.moved(event.position())

            override fun onExited(event: DragAndDropEvent) {
                topEdge.exited(leftWindow = event.toAndroidDragEvent().leftOverStatusBar(view))
                currentHover(false)
            }

            override fun onEnded(event: DragAndDropEvent) {
                val drag = event.toAndroidDragEvent()
                topEdge.ended(accepted = drag.result)?.let { currentDrop(drag.fileLinks(), it) }
                currentHover(false)
                currentActive(false)
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                val link = drag.fileLinks()
                val consumed = currentDrop(link, Offset(drag.x, drag.y))
                return consumed
            }
        }
    }
    dragAndDropTarget(shouldStartDragAndDrop = shouldStart, target = target)
}

private fun DragAndDropEvent.position(): Offset = toAndroidDragEvent().let { Offset(it.x, it.y) }

/** True when the drag left the window onto the status bar. In a split screen it may be over another app instead. */
internal fun DragEvent.leftOverStatusBar(view: View): Boolean {
    if (action != DragEvent.ACTION_DRAG_EXITED) return false
    val activity = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }
    return activity?.isInMultiWindowMode == false
}
