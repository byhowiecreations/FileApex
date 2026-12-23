package com.fileapex.domain.browse

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.util.PathUtils

/** Folders opened in each device's pane since the app started, newest first. Never written to disk. */
class LocationRecents {
    private val lock = Lock()
    private val byDevice = HashMap<String, List<String>>()

    fun record(deviceId: String, path: String) {
        val normalized = PathUtils.normalize(path)
        lock.withLock {
            byDevice[deviceId] = (listOf(normalized) + byDevice[deviceId].orEmpty().filter { it != normalized }).take(MAX)
        }
    }

    fun list(deviceId: String): List<String> = lock.withLock { byDevice[deviceId].orEmpty() }

    fun clear() = lock.withLock { byDevice.clear() }

    companion object {
        const val MAX = 16
    }
}
