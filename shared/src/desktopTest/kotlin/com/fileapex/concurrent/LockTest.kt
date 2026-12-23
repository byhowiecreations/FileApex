package com.fileapex.concurrent

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LockTest {
    @Test fun returnsTheBlockValue() {
        assertEquals(7, Lock().withLock { 7 })
    }

    @Test fun isReentrantOnTheSameThread() {
        val lock = Lock()
        assertEquals("inner", lock.withLock { lock.withLock { "inner" } })
    }

    @Test fun releasesWhenTheBlockThrows() {
        val lock = Lock()
        assertThrows(IllegalStateException::class.java) { lock.withLock { error("boom") } }
        val pool = Executors.newSingleThreadExecutor()
        try {
            assertEquals(1, pool.submit<Int> { lock.withLock { 1 } }.get(5, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun excludesOtherThreads() {
        val lock = Lock()
        var counter = 0
        val threads = 8
        val perThread = 20_000
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val futures = (1..threads).map {
                pool.submit {
                    start.await()
                    repeat(perThread) { lock.withLock { counter += 1 } }
                }
            }
            start.countDown()
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        assertEquals(threads * perThread, counter)
    }
}
