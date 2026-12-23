package com.fileapex.session

import com.fileapex.io.File
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.di.FileApexServices
import com.fileapex.util.TimeUtils
import com.fileapex.util.TimestampDiagnostics

/**
 * Thread-safe, timestamp-based browse unlock sessions for PIN-protected peers.
 *
 * Idle expiry is evaluated on demand from wall-clock epoch millis (Doze/sleep safe).
 * File transfers intentionally do **not** consult this manager.
 */
object DeviceSessionManager {
    private val lock = Lock()
    private val lastAccessedByDeviceId = mutableMapOf<String, Long>()

    /**
     * @return true when this peer may be browsed without re-entering PIN.
     */
    fun isSessionValid(deviceId: String): Boolean {
        lock.withLock {
            val lastAccessed = lastAccessedByDeviceId[deviceId] ?: return false
            val timeoutMs = FileApexServices.settings.pin.idleTimeout.value.toMillis()
            if (timeoutMs <= 0L) {
                // Immediate: valid until explicitly cleared (return Home).
                return true
            }
            return TimeUtils.isWithinWindow(lastAccessed, timeoutMs)
        }
    }

    /** Refresh last-access time after successful unlock or active folder navigation. */
    fun markDeviceAccessed(deviceId: String) {
        lock.withLock {
            lastAccessedByDeviceId[deviceId] =
                TimestampDiagnostics.mutatingNow("DeviceSessionManager.lastAccessed[$deviceId]")
        }
    }

    /** Drop browse unlock (e.g. user returned to the device list). */
    fun clearSession(deviceId: String) {
        lock.withLock {
            lastAccessedByDeviceId.remove(deviceId)
        }
    }

    fun clearAllSessions() {
        lock.withLock {
            lastAccessedByDeviceId.clear()
        }
    }
}
