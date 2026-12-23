package com.fileapex.cloud

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.domain.presence.LanPresenceTiming
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Firestore heartbeat while the share server runs; not the Android FGS recovery alarm. */
object CloudPresenceHeartbeat {
    private val monitor = Lock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var heartbeatJob: Job? = null

    fun start() {
        monitor.withLock {
            if (heartbeatJob?.isActive == true) return
            heartbeatJob = scope.launch {
                while (isActive) {
                    if (ServerLifecycleManager.isRunning) {
                        cancellableCatching { GoogleLinkCoordinator.publishScheduledPresenceHeartbeat() }
                            .onFailure { error ->
                                println("CloudPresenceHeartbeat: publish failed - ${error.message}")
                            }
                    }
                    delay(LanPresenceTiming.FIRESTORE_PRESENCE_HEARTBEAT_MS)
                }
            }
        }
    }

    fun stop() {
        monitor.withLock {
            heartbeatJob?.cancel()
            heartbeatJob = null
        }
    }
}
