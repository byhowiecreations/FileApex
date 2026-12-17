package com.fileapex.ui.dnd

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.fileapex.presentation.TransferDropUri
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A local file the user flicked or dragged to the top, with where the finger was in the window. */
class FlickRequest(
    val path: String,
    val label: String,
    val start: Offset,
    val speedPxPerSec: Float = 0f
)

/** Inbound transfer notice for foreground arrival animations on Android. */
class ForegroundArrival(
    val label: String,
    val localPath: String?,
    val count: Int
)

/** One-shot flick and foreground arrival events for the overlay host. */
object FlickBus {
    private val flow = MutableSharedFlow<FlickRequest>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val requests: SharedFlow<FlickRequest> = flow.asSharedFlow()

    private val arrivalFlow = MutableSharedFlow<ForegroundArrival>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val arrivals: SharedFlow<ForegroundArrival> = arrivalFlow.asSharedFlow()

    fun post(request: FlickRequest) {
        flow.tryEmit(request)
    }

    fun postArrival(arrival: ForegroundArrival) {
        arrivalFlow.tryEmit(arrival)
    }
}

/** Whether a flick-capable drag is under way, whether it hovers the top zone, and its approach proximity (0..1). */
object FlickDragState {
    var active by mutableStateOf(false)
    var hovering by mutableStateOf(false)
    var proximity by mutableFloatStateOf(0f)

    fun reset() {
        active = false
        hovering = false
        proximity = 0f
    }
}

/** Reads the link a file drag carries when it is dropped in the top zone. */
object FlickDropLink {
    /** A request for a local file's link, or null for a file on another device or text that is not a link. */
    fun requestFor(link: String, position: Offset, speedPxPerSec: Float = 0f): FlickRequest? {
        val parsed = TransferDropUri.parse(link) ?: return null
        return if (parsed.isLocal) FlickRequest(parsed.path, parsed.name, position, speedPxPerSec) else null
    }

    /** The zone takes every FileApex file drag dropped on it, so a drop there never falls through and moves a file. */
    fun consumes(link: String): Boolean = TransferDropUri.isTransferUri(link)
}
