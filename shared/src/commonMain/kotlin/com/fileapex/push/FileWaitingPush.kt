package com.fileapex.push

import com.fileapex.util.TimeUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class PushResult { Sent, Failed, Dead }

/** Asks once per queued file that a closed iPhone shows "a file is waiting"; the file itself never leaves the direct route. */
class FileWaitingPush(
    private val address: (deviceId: String) -> PushAddress?,
    private val send: suspend (PushAddress) -> PushResult,
    private val forget: (deviceId: String, dead: PushAddress) -> Unit,
    private val now: () -> Long = TimeUtils::now
) {
    private val lock = Mutex()
    private val toldRows = mutableMapOf<String, Long>()
    private val quietUntil = mutableMapOf<String, Long>()
    private val retryAt = mutableMapOf<String, Long>()

    suspend fun announce(rowId: String, deviceIds: Collection<String>) {
        for (id in deviceIds) {
            val target = address(id) ?: continue
            lock.withLock { announceTo(rowId, id, target) }
        }
    }

    /** The iPhone is open, so whatever is queued for it after it closes again is news. */
    suspend fun reached(deviceIds: Collection<String>) {
        lock.withLock { quietUntil.keys.removeAll(deviceIds.toSet()) }
    }

    private suspend fun announceTo(rowId: String, deviceId: String, target: PushAddress) {
        val at = now()
        toldRows.entries.removeAll { at - it.value > ROW_MEMORY_MS }
        val row = "$rowId/$deviceId"
        if (row in toldRows || at < (retryAt[deviceId] ?: 0L)) return
        if (at < (quietUntil[deviceId] ?: 0L)) {
            toldRows[row] = at
            return
        }
        when (send(target)) {
            PushResult.Sent -> {
                toldRows[row] = at
                quietUntil[deviceId] = at + QUIET_MS
                retryAt.remove(deviceId)
            }
            PushResult.Failed -> retryAt[deviceId] = at + RETRY_MS
            PushResult.Dead -> forget(deviceId, target)
        }
    }

    companion object {
        /** Files queued within this time of a notification are covered by it. */
        const val QUIET_MS = 2L * 60_000L
        private const val RETRY_MS = 60_000L
        /** Longer than a file waits in the queue. */
        private const val ROW_MEMORY_MS = 25L * 60 * 60_000L
    }
}
