package com.fileapex.network

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.concurrent.ConcurrentHashMap

/**
 * Counts rejected or anonymous requests per source address in a sliding window so a scanner is slowed down
 * instead of answered at full speed. Holds only a short list of timestamps per address, in memory.
 */
class AuthFailureThrottle(private val limit: Int = 30, private val windowMs: Long = 60_000L) {
    private class Window {
        val lock = Lock()
        val times = ArrayDeque<Long>()
    }

    private val hits = ConcurrentHashMap<String, Window>()

    /** Records one request from [source] and returns true when it is over the limit for the window. */
    fun hitAndCheck(source: String, nowMs: Long): Boolean {
        val window = hits.computeIfAbsent(source) { Window() }
        window.lock.withLock {
            val queue = window.times
            while (queue.isNotEmpty() && nowMs - queue.first() > windowMs) queue.removeFirst()
            queue.addLast(nowMs)
            return queue.size > limit
        }
    }

    /** True when [source] already has [limit] or more requests in the window. Records nothing. */
    fun isLimited(source: String, nowMs: Long): Boolean {
        val window = hits[source] ?: return false
        window.lock.withLock {
            val queue = window.times
            while (queue.isNotEmpty() && nowMs - queue.first() > windowMs) queue.removeFirst()
            return queue.size >= limit
        }
    }

    fun clear(source: String) {
        hits.remove(source)
    }

    fun clearAll() {
        hits.clear()
    }

    fun clearIdle(nowMs: Long) {
        hits.entries.removeAll { (_, window) -> window.lock.withLock { window.times.isEmpty() || nowMs - window.times.last() > windowMs } }
    }
}
