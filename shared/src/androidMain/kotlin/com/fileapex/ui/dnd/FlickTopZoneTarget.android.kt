package com.fileapex.ui.dnd

import android.content.ClipDescription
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
    val target = remember {
        object : DragAndDropTarget {
            override fun onStarted(event: DragAndDropEvent) {
                currentActive(true)
            }

            override fun onEntered(event: DragAndDropEvent) {
                currentHover(true)
            }

            override fun onExited(event: DragAndDropEvent) = currentHover(false)

            override fun onEnded(event: DragAndDropEvent) {
                currentHover(false)
                currentActive(false)
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                val link = drag.clipData?.getItemAt(0)?.text?.toString().orEmpty()
                val consumed = currentDrop(link, Offset(drag.x, drag.y))
                return consumed
            }
        }
    }
    dragAndDropTarget(shouldStartDragAndDrop = shouldStart, target = target)
}
