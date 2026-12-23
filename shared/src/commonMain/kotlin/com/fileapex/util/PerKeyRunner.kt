package com.fileapex.util

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Work for one device never waits for work for another. Each key (a device id) gets its own coroutine: a second request
 * for a key that is already running is not queued behind a lock, it asks the running job to go round once more when it
 * is done, so a burst of events costs one extra run. A slow, dead or failing key therefore holds up nobody else.
 */
class PerKeyRunner(private val scope: CoroutineScope) {
    private val lock = Lock()
    private val running = HashMap<String, Job>()
    private val again = HashSet<String>()

    fun launch(key: String, work: suspend () -> Unit) {
        lock.withLock {
            if (running[key]?.isActive == true) {
                again += key
                return
            }
            running[key] = scope.launch {
                val me = coroutineContext[Job]
                try {
                    var goAgain = true
                    while (goAgain) {
                        lock.withLock { again.remove(key) }
                        try {
                            work()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            println("PerKeyRunner: work for a device failed - ${error::class.simpleName}")
                        }
                        // Deciding to stop and leaving the table is one step, so a request made in between is never lost.
                        goAgain = lock.withLock {
                            if (again.remove(key)) {
                                true
                            } else {
                                if (running[key] === me) running.remove(key)
                                false
                            }
                        }
                    }
                } finally {
                    lock.withLock { if (running[key] === me) running.remove(key) }
                }
            }
        }
    }

    fun isRunning(key: String): Boolean = lock.withLock { running[key]?.isActive == true }
}
