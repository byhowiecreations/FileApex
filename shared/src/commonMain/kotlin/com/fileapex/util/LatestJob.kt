package com.fileapex.util

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs one job at a time in [scope]: starting a new one cancels the previous, and [cancel] stops it. Used where a late
 * result must never overwrite a newer request or reappear after the user closed the screen.
 */
class LatestJob(private val scope: CoroutineScope) {
    private val monitor = Lock()
    private var current: Job? = null

    fun launch(block: suspend CoroutineScope.() -> Unit): Job {
        monitor.withLock {
            current?.cancel()
            return scope.launch(block = block).also { current = it }
        }
    }

    fun cancel() {
        monitor.withLock {
            current?.cancel()
            current = null
        }
    }
}
