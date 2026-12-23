package com.fileapex.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Reads a source that pushes its chunks from its own thread and cannot be asked to slow down (PhotoKit's data request).
 * The source's thread waits in `push` until the reader has room, so at most [CAPACITY] chunks wait in memory.
 */
object PushedChunks {
    const val CAPACITY = 2

    fun interface Cancel { fun cancel() }

    /**
     * [start] begins the source and returns how to stop it. The source calls `push` for each chunk in order, which returns false
     * once the reader has stopped, and `finish` once, with the failure if there was one. A failure is rethrown here.
     */
    suspend fun read(
        start: (push: (ByteArray) -> Boolean, finish: (Throwable?) -> Unit) -> Cancel,
        onChunk: suspend (ByteArray) -> Unit
    ) = coroutineScope {
        val chunks = Channel<ByteArray>(CAPACITY)
        // A source may push from inside start, so start runs beside the reader where its thread may wait.
        val started = async(Dispatchers.IO) {
            start({ chunk -> chunks.trySendBlocking(chunk).isSuccess }, { failure -> chunks.close(failure) })
        }
        try {
            for (chunk in chunks) onChunk(chunk)
        } finally {
            chunks.cancel()
            withContext(NonCancellable) { started.await().cancel() }
        }
    }
}
