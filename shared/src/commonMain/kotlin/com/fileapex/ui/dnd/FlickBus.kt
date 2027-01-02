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

/** Local files the user flicked or dragged to the top, with where the finger was in the window. [label] names the first. */
class FlickRequest(
    val paths: List<String>,
    val label: String,
    val start: Offset,
    val speedPxPerSec: Float = 0f
) {
    val path: String get() = paths.first()
}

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

/** Reads the links a file drag carries when it is dropped in the top zone. */
object FlickDropLink {
    /** A request for links to local files, or null for files on another device or text that is not a link. */
    fun requestFor(link: String, position: Offset, speedPxPerSec: Float = 0f): FlickRequest? {
        val local = link.lines().mapNotNull(TransferDropUri::parse).filter { it.isLocal }
        if (local.isEmpty()) return null
        return FlickRequest(local.map { it.path }, local.first().name, position, speedPxPerSec)
    }

    /** A drop in the top zone: local files go to [post] while the zone is switched on. True when the zone took the drag. */
    fun dropInZone(link: String, position: Offset, enabled: Boolean, post: (FlickRequest) -> Unit = FlickBus::post): Boolean {
        if (enabled) requestFor(link, position)?.let(post)
        return consumes(link)
    }

    /** The zone takes every FileApex file drag dropped on it, so a drop there never falls through and moves a file. */
    fun consumes(link: String): Boolean = TransferDropUri.isTransferUri(link)
}
