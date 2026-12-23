package com.fileapex.domain.transfer

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.platform.runOnMain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.UIKit.UIApplication

/**
 * Keeps the screen from sleeping while a transfer runs, since iOS suspends the app soon after it locks.
 * A leaked hold ends after [safetyMs] so the screen can still sleep.
 */
internal class IdleTimerHold(private val safetyMs: Long, private val apply: (Boolean) -> Unit) {
    private val lock = Lock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var holds = 0
    private var safety: Job? = null

    fun acquire() = lock.withLock {
        val first = holds == 0
        holds++
        if (first) apply(true)
        safety?.cancel()
        safety = scope.launch { delay(safetyMs); releaseAll() }
    }

    fun release() = lock.withLock {
        if (holds == 0) return@withLock
        holds--
        if (holds == 0) finish()
    }

    fun releaseAll() = lock.withLock {
        if (holds == 0) return@withLock
        holds = 0
        finish()
    }

    private fun finish() {
        safety?.cancel()
        safety = null
        apply(false)
    }
}

private val hold = IdleTimerHold(60 * 60 * 1000L) { disabled -> runOnMain { UIApplication.sharedApplication.idleTimerDisabled = disabled } }

internal actual object TransferWakeLockCoordinator {
    actual fun acquire() = hold.acquire()

    actual fun release() = hold.release()

    actual fun releaseAll() = hold.releaseAll()
}
