package com.fileapex.util


import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlin.concurrent.Volatile

/** A value built once, however many threads ask for it at the same time. */
class SingleInstance<T : Any>(private val build: () -> T) {
    private val monitor = Lock()
    @Volatile
    private var value: T? = null

    fun get(): T = value ?: monitor.withLock { value ?: build().also { value = it } }
}
