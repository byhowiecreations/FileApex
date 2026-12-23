package com.fileapex.util

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommonHelpersTest {
    @Test fun accessOrderedMapMatchesTheJdkAccessOrderMap() {
        val limit = 5
        val reference = object : LinkedHashMap<Int, Int>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Int>?) = size > limit
        }
        val ours = AccessOrderedMap<Int, Int>(limit)
        val random = Random(7)
        repeat(5_000) { step ->
            val key = random.nextInt(9)
            when (random.nextInt(5)) {
                0 -> { reference[key] = step; ours[key] = step }
                1 -> assertEquals(reference[key], ours[key])
                2 -> assertEquals(reference.remove(key), ours.remove(key))
                3 -> assertEquals(reference.containsKey(key), ours.containsKey(key))
                else -> assertEquals(reference.size, ours.size)
            }
            assertEquals("step $step", reference.entries.map { it.key to it.value }, ours.entries.map { it.key to it.value })
        }
    }

    @Test fun accessOrderedMapIsUnboundedWithoutALimit() {
        val map = AccessOrderedMap<Int, Int>()
        repeat(1_000) { map[it] = it }
        assertEquals(1_000, map.size)
        map.values.removeAll { it % 2 == 0 }
        assertEquals(500, map.size)
        map.clear()
        assertTrue(map.isEmpty())
    }

    @Test fun mergeBehavesLikeTheJdkMerge() {
        val map = HashMap<String, Long>()
        assertEquals(5L, map.merge("a", 5L) { x, y -> maxOf(x, y) })
        assertEquals(9L, map.merge("a", 9L) { x, y -> maxOf(x, y) })
        assertEquals(9L, map.merge("a", 2L) { x, y -> maxOf(x, y) })
        assertEquals(9L, map["a"])
        assertEquals(null, map.merge("a", 1L) { _, _ -> null })
        assertTrue("a" !in map)
    }

    @Test fun monotonicNanosNeverGoesBackwardsAndMeasuresSleeps() {
        val first = monotonicNanos()
        Thread.sleep(20)
        val second = monotonicNanos()
        assertTrue(second - first >= 15_000_000L)
        assertTrue(second - first < 5_000_000_000L)
    }

    @Test fun randomUuidIsAVersion4Uuid() {
        val shape = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
        val seen = (1..200).map { randomUuidString() }
        seen.forEach { assertTrue(it, shape.matches(it)) }
        assertEquals(200, seen.toSet().size)
        assertNotEquals(randomUuidString(), randomUuidString())
        java.util.UUID.fromString(seen.first())
    }

    @Test fun addExactOrNullDetectsOverflowLikeTheJdk() {
        assertEquals(7L, addExactOrNull(3L, 4L))
        assertEquals(Long.MAX_VALUE, addExactOrNull(Long.MAX_VALUE - 1, 1L))
        assertEquals(null, addExactOrNull(Long.MAX_VALUE, 1L))
        assertEquals(null, addExactOrNull(Long.MIN_VALUE, -1L))
        assertEquals(Long.MIN_VALUE, addExactOrNull(Long.MIN_VALUE + 1, -1L))
    }

    @Test fun bigEndianHelpersMatchByteBuffer() {
        for (n in listOf(0, 1, -1, 255, 65_536, Int.MAX_VALUE, Int.MIN_VALUE, 123_456_789)) {
            val expected = java.nio.ByteBuffer.allocate(4).putInt(n).array()
            assertTrue(expected.contentEquals(n.toBigEndianBytes()))
            assertEquals(n, expected.readBigEndianInt(0))
        }
        for (n in listOf(0L, 1L, -1L, Long.MAX_VALUE, Long.MIN_VALUE, 0x0102030405060708L)) {
            val expected = java.nio.ByteBuffer.allocate(8).putLong(n).array()
            assertTrue(expected.contentEquals(n.toBigEndianBytes()))
            assertEquals(n, expected.readBigEndianLong(0))
        }
        val shifted = byteArrayOf(9, 9) + 77.toBigEndianBytes()
        assertEquals(77, shifted.readBigEndianInt(2))
    }
}
