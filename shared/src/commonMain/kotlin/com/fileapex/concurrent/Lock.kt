package com.fileapex.concurrent

/** A reentrant mutual-exclusion lock: `ReentrantLock` on the JVM, `NSRecursiveLock` on Apple platforms. */
expect class Lock() {
    fun lock()
    fun unlock()
}

inline fun <T> Lock.withLock(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}
