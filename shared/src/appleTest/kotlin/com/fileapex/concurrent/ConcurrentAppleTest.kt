package com.fileapex.concurrent

import kotlin.concurrent.AtomicInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import platform.Foundation.NSThread
import platform.posix.usleep
import kotlinx.cinterop.ExperimentalForeignApi

@OptIn(ExperimentalForeignApi::class)
class ConcurrentAppleTest {
    private fun runOnThreads(count: Int, body: (Int) -> Unit) {
        val done = AtomicInt(0)
        repeat(count) { i ->
            NSThread.detachNewThreadWithBlock { body(i); done.incrementAndGet() }
        }
        while (done.value < count) usleep(1000u)
    }

    @Test fun atomicsCountExactlyUnderContention() {
        val n = AtomicInteger()
        val l = AtomicLong(5L)
        runOnThreads(8) { repeat(2_000) { n.incrementAndGet(); l.addAndGet(2L) } }
        assertEquals(16_000, n.get())
        assertEquals(5L + 32_000L, l.get())
        assertTrue(n.compareAndSet(16_000, 1))
        assertFalse(n.compareAndSet(16_000, 2))
        assertEquals(1, n.getAndSet(9))
        assertEquals(9, n.getAndIncrement())
        assertEquals(10, n.get())
        assertEquals(9, n.decrementAndGet())
        assertEquals(19, n.addAndGet(10))
    }

    @Test fun booleanAndReferenceFollowJavaSemantics() {
        val b = AtomicBoolean(false)
        assertTrue(b.compareAndSet(false, true))
        assertFalse(b.compareAndSet(false, true))
        assertTrue(b.getAndSet(false))
        assertFalse(b.get())
        val first = "a"
        val ref = AtomicReference(first)
        assertFalse(ref.compareAndSet("b", "c"))
        assertTrue(ref.compareAndSet(first, "c"))
        assertEquals("c", ref.getAndSet("d"))
        assertEquals("d", ref.get())
        assertEquals("e", ref.updateAndGet { "e" })
    }

    @Test fun lockIsReentrantAndExcludesOtherThreads() {
        val lock = Lock()
        var counter = 0
        runOnThreads(6) { repeat(1_000) { lock.withLock { lock.withLock { counter++ } } } }
        assertEquals(6_000, counter)
    }

    @Test fun mapCompoundOperationsAreAtomic() {
        val map = ConcurrentHashMap<String, Int>()
        runOnThreads(8) { repeat(500) { map.merge("k", 1) { a, b -> a + b }; map.computeIfAbsent("x") { 7 } } }
        assertEquals(4_000, map["k"])
        assertEquals(7, map["x"])
        assertNull(map.putIfAbsent("y", 1))
        assertEquals(1, map.putIfAbsent("y", 2))
        assertFalse(map.remove("y", 5))
        assertTrue(map.remove("y", 1))
        assertEquals(3, map.compute("z") { _, old -> (old ?: 2) + 1 })
        assertNull(map.compute("z") { _, _ -> null })
        assertFalse(map.containsKey("z"))
    }

    @Test fun viewsAreLiveForRemovalAndSafeToIterateWhileMutating() {
        val map = ConcurrentHashMap<Int, Int>()
        repeat(10) { map[it] = it }
        map.entries.removeAll { it.value % 2 == 0 }
        assertEquals(5, map.size)
        map.values.removeAll { it > 6 }
        assertEquals(setOf(1, 3, 5), map.keys.toSet())
        for (key in map.keys) map[key + 100] = 0
        assertEquals(6, map.size)
        map.keys.remove(1)
        assertFalse(map.containsKey(1))
        val set = concurrentSet<String>()
        assertTrue(set.add("a")); assertFalse(set.add("a"))
        runOnThreads(4) { i -> repeat(100) { set.add("$i-$it") } }
        assertEquals(401, set.size)
    }

    @Test fun boundedDispatcherRunsWork() {
        val dispatcher = boundedDispatcher("test-pool", 2, 5L)
        val done = AtomicInt(0)
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withContext(dispatcher) { done.incrementAndGet() }
        }
        assertEquals(1, done.value)
    }
}
