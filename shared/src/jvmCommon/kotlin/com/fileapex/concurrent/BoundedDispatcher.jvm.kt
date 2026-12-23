package com.fileapex.concurrent

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher

actual fun boundedDispatcher(name: String, threads: Int, keepAliveSeconds: Long): CoroutineDispatcher {
    val counter = AtomicInteger(0)
    val executor = ThreadPoolExecutor(threads, threads, keepAliveSeconds, TimeUnit.SECONDS, LinkedBlockingQueue()) { runnable ->
        Thread(runnable, "$name-${counter.incrementAndGet()}").apply { isDaemon = true }
    }
    executor.allowCoreThreadTimeOut(true)
    return executor.asCoroutineDispatcher()
}
