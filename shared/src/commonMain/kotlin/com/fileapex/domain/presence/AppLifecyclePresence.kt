package com.fileapex.domain.presence

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What a phone that is suspended in the background tells its peers: it says goodbye on the way out, so they show it
 * offline at once, stops advertising so the system has nothing stale to drop, and on the way back in rebuilds its
 * server and advertises again, because the system reclaims listening sockets and drops network announcements while
 * the app is suspended and never says so.
 */
class AppLifecyclePresence(
    private val rebuildServer: suspend () -> Unit,
    private val readvertise: () -> Unit,
    private val onForeground: () -> Unit,
    private val stopAdvertising: () -> Unit,
    private val onBackground: () -> Unit,
    private val sayGoodbye: suspend () -> Unit,
    /** True while the system keeps the app running for a transfer after it left the front. */
    private val transferContinues: () -> Boolean = { false }
) {
    private val turn = Mutex()
    private var active = false
    private var leftOnce = false
    private var leaving = false

    suspend fun becameActive() = turn.withLock {
        leaving = false
        if (active) return@withLock
        active = true
        if (leftOnce) rebuildServer()
        readvertise()
        onForeground()
    }

    suspend fun enteredBackground() = turn.withLock {
        if (!active) return@withLock
        if (transferContinues()) leaving = true else leave()
    }

    /** The transfer that kept the app running is over: what leaving put off happens now, unless the owner came back. */
    suspend fun transferEnded() = turn.withLock { if (leaving) leave() }

    private suspend fun leave() {
        leaving = false
        active = false
        leftOnce = true
        sayGoodbye()
        stopAdvertising()
        onBackground()
    }
}
