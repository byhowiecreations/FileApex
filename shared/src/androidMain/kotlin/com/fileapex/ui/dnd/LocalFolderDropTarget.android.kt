package com.fileapex.ui.dnd

import android.content.ClipDescription
import android.content.res.Resources
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import com.fileapex.di.FileApexServices
import com.fileapex.platform.TransferHapticKind
import com.fileapex.platform.performAndroidTransferHaptic

private const val FLICK_SPEED_DP_PER_SEC = 700f
private const val FLICK_SAMPLES_KEPT = 16

private fun dragPosition(event: DragAndDropEvent): Offset {
    val drag = event.toAndroidDragEvent()
    return Offset(drag.x, drag.y)
}

@OptIn(ExperimentalFoundationApi::class)
actual fun Modifier.localFolderDropTarget(
    enabled: Boolean,
    onFiles: (List<String>) -> Unit,
    onHoverChanged: (Boolean) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnded: () -> Unit,
): Modifier = composed {
    if (!enabled) return@composed this
    val view = LocalView.current
    dragAndDropTarget(
        shouldStartDragAndDrop = { event ->
            event.toAndroidDragEvent().clipDescription
                ?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true
        },
        target = object : DragAndDropTarget {
            private val samples = ArrayList<FlickGesture.Sample>()
            private var wasInZone = false

            private fun record(position: Offset) {
                samples += FlickGesture.Sample(position.x, position.y, SystemClock.uptimeMillis())
                while (samples.size > FLICK_SAMPLES_KEPT) samples.removeAt(0)
            }

            /** A drag that is still moving up fast at release is a flick, wherever it was let go. */
            private fun releasedAsFlick(position: Offset): Pair<Boolean, Float> {
                record(position)
                val density = Resources.getSystem().displayMetrics.density
                val config = FlickGesture.Config(
                    minSpeedPxPerSec = FLICK_SPEED_DP_PER_SEC * density,
                    maxSidewaysRatio = 0.6f,
                    windowMs = 120L,
                    minTravelPx = 12f * density
                )
                val isFlick = FlickGesture.isUpwardFlick(samples, config)
                val speed = FlickGesture.upwardSpeedPxPerSec(samples, config.windowMs)
                return isFlick to speed
            }

            override fun onEntered(event: DragAndDropEvent) {
                samples.clear()
                wasInZone = false
                onHoverChanged(true)
                moved(dragPosition(event))
            }

            override fun onMoved(event: DragAndDropEvent) {
                moved(dragPosition(event))
            }

            /** In the top zone the folder under the finger is not a target, so its highlight is cleared. */
            private fun moved(position: Offset) {
                record(position)
                val effects = FileApexServices.settings.transferEffects
                val density = Resources.getSystem().displayMetrics.density
                val dragTopAllowed = effects.dragToTopEnabled.value
                val inZone = dragTopAllowed && FlickZone.contains(position.y, density)
                FlickDragState.proximity = if (dragTopAllowed) FlickZone.proximity(position.y, density) else 0f
                FlickDragState.hovering = inZone
                if (inZone && !wasInZone) {
                    performAndroidTransferHaptic(view, TransferHapticKind.ZoneEnter)
                }
                wasInZone = inZone
                if (inZone) onHoverChanged(false) else onDragMove(position)
            }

            override fun onExited(event: DragAndDropEvent) {
                onHoverChanged(false)
            }

            override fun onEnded(event: DragAndDropEvent) {
                wasInZone = false
                FlickDragState.reset()
                onDragEnded()
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                val position = dragPosition(event)
                val text = event.toAndroidDragEvent().clipData
                    ?.getItemAt(0)
                    ?.text
                    ?.toString()
                    .orEmpty()
                if (!text.startsWith("fileapex-transfer://")) return false
                val effects = FileApexServices.settings.transferEffects
                val density = Resources.getSystem().displayMetrics.density
                val inZone = effects.dragToTopEnabled.value && FlickZone.contains(position.y, density)
                val (flicked, speed) = releasedAsFlick(position)
                val allowFlick = effects.flickToSendEnabled.value && flicked
                if (inZone || allowFlick) {
                    performAndroidTransferHaptic(view, TransferHapticKind.Commit)
                    FlickDropLink.requestFor(text, position, speed)?.let(FlickBus::post)
                    return FlickDropLink.consumes(text)
                }
                onDragMove(position)
                onFiles(listOf(text))
                return true
            }
        }
    )
}
