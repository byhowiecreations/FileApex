package com.fileapex.ui.kinetic

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.fileapex.di.FileApexServices
import com.fileapex.presentation.DeviceListRow
import com.fileapex.ui.kineticFractionKey
import kotlin.math.roundToInt

private val KINETIC_SNAP_THRESHOLD = 10.dp

/** Dragging a device orb: saves its position, and with Position guides on snaps it into line and draws the guides. */
@Composable
internal fun KineticScope.rememberKineticNodeDrag(index: Int, row: DeviceListRow, nodeCx: Float, nodeCy: Float): Modifier {
    with(inputs) { with(frame) { with(live) {
        val latestNodeCx by rememberUpdatedState(nodeCx)
        val latestNodeCy by rememberUpdatedState(nodeCy)
        val guidesEnabled by FileApexServices.settings.kinetic.positionGuidesEnabled.collectAsState()
        val hapticsEnabled by FileApexServices.settings.transferEffects.hapticFeedbackEnabled.collectAsState()
        val haptics = LocalHapticFeedback.current
        val otherNodes by rememberUpdatedState(effectiveNodePositions.filterIndexed { i, _ -> i != index })
        val hubPoint by rememberUpdatedState(Offset(centerX, centerY))
        // Do not key on nodeCx/nodeCy: that restarts the gesture mid-drag and locks nodes.
        return Modifier
            .pointerInput(row.deviceId, layoutBucket) {
                    var dragX = 0f
                    var dragY = 0f
                    var dragged = false
                    var placeX = 0f
                    var placeY = 0f
                    fun saveDrag(persist: Boolean) {
                        if (!dragged || widthPx <= 1f || heightPx <= 1f) return
                        val edge = with(density) { 64.dp.toPx() }.coerceAtMost(widthPx * 0.16f)
                        val top = with(density) { 55.dp.toPx() }.coerceAtMost(heightPx * 0.12f)
                        val bottom = with(density) { 76.dp.toPx() }.coerceAtMost(heightPx * 0.15f)
                        val maxX = (widthPx - edge).coerceAtLeast(edge)
                        val maxY = (heightPx - bottom).coerceAtLeast(top)
                        val px = placeX.coerceIn(edge, maxX).roundToInt().toFloat().coerceIn(edge, maxX)
                        val py = placeY.coerceIn(top, maxY).roundToInt().toFloat().coerceIn(top, maxY)
                        FileApexServices.settings.kinetic.setNodeOffsets(
                            mapOf(
                                kineticFractionKey(layoutBucket, row.deviceId) to
                                    Pair((px / widthPx).coerceIn(0f, 1f), (py / heightPx).coerceIn(0f, 1f))
                            ),
                            persist = persist
                        )
                    }
                    detectDragGestures(
                        onDragStart = {
                            activeRadialNodeId = null
                            dragged = false
                            dragX = latestNodeCx
                            dragY = latestNodeCy
                            placeX = dragX
                            placeY = dragY
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragged = true
                            dragX += dragAmount.x
                            dragY += dragAmount.y
                            val snap = KineticSnap.snap(
                                raw = Offset(dragX, dragY),
                                hub = hubPoint,
                                others = otherNodes,
                                thresholdPx = if (guidesEnabled) with(density) { KINETIC_SNAP_THRESHOLD.toPx() } else 0f
                            )
                            if (snap.guides.isNotEmpty() && snap.guides != snapGuides && hapticsEnabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            snapGuides = snap.guides
                            placeX = snap.position.x
                            placeY = snap.position.y
                            saveDrag(persist = false)
                        },
                        onDragCancel = {
                            snapGuides = emptyList()
                            saveDrag(persist = true)
                        },
                        onDragEnd = {
                            snapGuides = emptyList()
                            saveDrag(persist = true)
                        }
                    )
                }
    } } }
}
