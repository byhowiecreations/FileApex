package com.fileapex.concurrent

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConcurrentCollectionsTest {
    private fun runOnThreads(threads: Int, work: (Int) -> Unit) {
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val futures = (0 until threads).map { id -> pool.submit { start.await(); work(id) } }
            start.countDown()
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun mapBehavesAsAMutableMap() {
        val map = ConcurrentHashMap<String, Int>()
        assertNull(map.put("a", 1))
        assertEquals(1, map.put("a", 2))
        assertEquals(2, map["a"])
        assertTrue(map.containsKey("a"))
        map["b"] = 5
        assertEquals(setOf("a", "b"), map.keys.toSet())
        assertEquals(2, map.size)
        assertEquals(5, map.remove("b"))
        map.clear()
        assertTrue(map.isEmpty())
    }

    @Test fun putIfAbsentKeepsTheFirstValue() {
        val map = ConcurrentHashMap<String, String>()
        assertNull(map.putIfAbsent("k", "first"))
        assertEquals("first", map.putIfAbsent("k", "second"))
        assertEquals("first", map["k"])
    }

    @Test fun computeIfAbsentBuildsTheValueOnceUnderContention() {
        val map = ConcurrentHashMap<String, Any>()
        val built = AtomicInteger(0)
        val seen = java.util.Collections.synchronizedSet(HashSet<Any>())
        runOnThreads(8) { seen += map.computeIfAbsent("k") { built.incrementAndGet(); Any() } }
        assertEquals(1, built.get())
        assertEquals(1, seen.size)
    }

    @Test fun computeAndMergeAreAtomic() {
        val map = ConcurrentHashMap<String, Long>()
        runOnThreads(8) { repeat(5_000) { map.merge("n", 1L) { a, b -> a + b } } }
        assertEquals(40_000L, map["n"])
        runOnThreads(8) { repeat(1_000) { map.compute("c") { _, old -> (old ?: 0L) + 1L } } }
        assertEquals(8_000L, map["c"])
        assertNull(map.compute("c") { _, _ -> null })
        assertFalse(map.containsKey("c"))
    }

    @Test fun concurrentSetAddsOnce() {
        val set = concurrentSet<String>()
        assertTrue(set.add("x"))
        assertFalse(set.add("x"))
        assertTrue("x" in set)
        assertTrue(set.remove("x"))
        assertFalse(set.remove("x"))
        val winners = AtomicInteger(0)
        runOnThreads(8) { if (set.add("same")) winners.incrementAndGet() }
        assertEquals(1, winners.get())
    }

    @Test fun atomicsCountAcrossThreads() {
        val int = AtomicInteger(0)
        val long = AtomicLong(10L)
        runOnThreads(8) { repeat(1_000) { int.incrementAndGet(); long.addAndGet(2L) } }
        assertEquals(8_000, int.get())
        assertEquals(16_010L, long.get())
        assertEquals(8_000, int.getAndIncrement())
        assertEquals(8_001, int.decrementAndGet() + 1)
        assertEquals(16_010L, long.getAndSet(5L))
        assertTrue(long.compareAndSet(5L, 6L))
        assertFalse(long.compareAndSet(5L, 7L))
    }

    @Test fun atomicBooleanAndReferenceSwapOnlyOnce() {
        val flag = AtomicBoolean(false)
        val wins = AtomicInteger(0)
        runOnThreads(8) { if (flag.compareAndSet(false, true)) wins.incrementAndGet() }
        assertEquals(1, wins.get())
        assertTrue(flag.get())
        val ref = AtomicReference<String?>(null)
        assertTrue(ref.compareAndSet(null, "a"))
        assertFalse(ref.compareAndSet(null, "b"))
        ref.set("c")
        assertEquals("c", ref.get())
    }

    @Test fun removeWithValueOnlyRemovesAMatchingEntry() {
        val map = ConcurrentHashMap<String, String>()
        map["k"] = "v"
        assertFalse(map.remove("k", "other"))
        assertTrue(map.containsKey("k"))
        assertTrue(map.remove("k", "v"))
        assertFalse(map.containsKey("k"))
        assertFalse(map.remove("k", "v"))
    }
}
