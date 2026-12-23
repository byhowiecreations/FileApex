package com.fileapex.concurrent

import platform.Foundation.NSRecursiveLock

actual class Lock actual constructor() {
    private val native = NSRecursiveLock()

    actual fun lock() = native.lock()

    actual fun unlock() = native.unlock()
}
