package com.fileapex.iroh

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Tells every open Iroh endpoint (paired devices, Friends, shared links) that the network may have changed. Android does
 * not report that to native code; a needless call does no harm.
 */
object IrohNetworkChange {
    private val events = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    fun announce() {
        events.tryEmit(Unit)
    }

    /** Runs [onChange] for each announcement until the calling coroutine ends. */
    suspend fun collect(onChange: suspend () -> Unit): Nothing = events.collect { onChange() }
}
