package com.fileapex.ui.arrival

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArrivalBatcherTest {
    @Test
    fun singleFileFlushesAfterWindow() {
        val batcher = ArrivalBatcher(windowMs = 300L, maxWaitMs = 650L)
        batcher.add(listOf("a.jpg"), listOf("/tmp/a.jpg"), senderName = "Moto", nowMs = 1_000L)
        assertNull(batcher.flushIfDue(1_250L))
        val batch = batcher.flushIfDue(1_300L)!!
        assertEquals(listOf("a.jpg"), batch.fileNames)
        assertEquals(listOf("/tmp/a.jpg"), batch.localPaths)
        assertEquals("Moto", batch.senderName)
        assertNull(batcher.flushIfDue(2_000L))
    }

    @Test
    fun burstOfFilesWithinWindowCoalescesIntoOneStack() {
        val batcher = ArrivalBatcher(windowMs = 300L, maxWaitMs = 650L)
        batcher.add(listOf("a.jpg"), listOf("/tmp/a.jpg"), senderName = "Moto", nowMs = 1_000L)
        batcher.add(listOf("b.jpg"), listOf("/tmp/b.jpg"), senderName = "Moto", nowMs = 1_120L)
        batcher.add(listOf("c.jpg"), listOf("/tmp/c.jpg"), senderName = "Moto", nowMs = 1_240L)

        assertNull(batcher.flushIfDue(1_400L))
        val batch = batcher.flushIfDue(1_540L)!!
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), batch.fileNames)
        assertEquals(listOf("/tmp/a.jpg", "/tmp/b.jpg", "/tmp/c.jpg"), batch.localPaths)
    }

    @Test
    fun longStreamFlushesAtMaxWaitInsteadOfStarving() {
        val batcher = ArrivalBatcher(windowMs = 300L, maxWaitMs = 650L)
        batcher.add(listOf("1.jpg"), listOf("/1"), null, nowMs = 1_000L)
        batcher.add(listOf("2.jpg"), listOf("/2"), null, nowMs = 1_250L)
        batcher.add(listOf("3.jpg"), listOf("/3"), null, nowMs = 1_500L)

        val batch = batcher.flushIfDue(1_650L)!!
        assertEquals(3, batch.fileNames.size)
    }
}
