package com.fileapex.util

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A source that pushes chunks from its own thread (PhotoKit) is read at the reader's pace with only a few chunks held. */
class PushedChunksTest {
    @Test
    fun theProducerWaitsForTheReaderSoFewChunksAreHeld() = runBlocking {
        val pushed = AtomicInteger()
        val read = AtomicInteger()
        var mostAhead = 0
        val total = 60
        PushedChunks.read(
            start = { push, finish ->
                Thread {
                    for (i in 0 until total) {
                        if (!push(byteArrayOf(i.toByte()))) return@Thread
                        pushed.incrementAndGet()
                    }
                    finish(null)
                }.start()
                PushedChunks.Cancel {}
            },
            onChunk = { chunk ->
                assertEquals(read.get().toByte(), chunk[0])
                read.incrementAndGet()
                mostAhead = maxOf(mostAhead, pushed.get() - read.get())
                delay(2)
            }
        )
        assertEquals(total, read.get())
        assertTrue("the producer ran $mostAhead chunks ahead", mostAhead <= PushedChunks.CAPACITY + 1)
    }

    @Test
    fun aFailureReportedByTheSourceReachesTheReader() = runBlocking {
        try {
            PushedChunks.read(
                start = { push, finish ->
                    Thread { push(byteArrayOf(1)); finish(IllegalStateException("gone")) }.start()
                    PushedChunks.Cancel {}
                },
                onChunk = {}
            )
            fail("the failure was swallowed")
        } catch (e: IllegalStateException) {
            assertEquals("gone", e.message)
        }
    }

    @Test
    fun aReaderThatStopsCancelsTheSourceAndUnblocksIt() = runBlocking {
        val cancelled = AtomicBoolean(false)
        val producerDone = CountDownLatch(1)
        val refused = AtomicBoolean(false)
        try {
            PushedChunks.read(
                start = { push, _ ->
                    Thread {
                        var i = 0
                        while (push(byteArrayOf(i++.toByte()))) Unit
                        refused.set(true)
                        producerDone.countDown()
                    }.start()
                    PushedChunks.Cancel { cancelled.set(true) }
                },
                onChunk = { chunk -> if (chunk[0] >= 3) throw CancellationException("reader stopped") }
            )
        } catch (e: CancellationException) {
            assertEquals("reader stopped", e.message)
        }
        assertTrue(cancelled.get())
        assertTrue("the producer stayed blocked", producerDone.await(5, TimeUnit.SECONDS))
        assertTrue(refused.get())
    }

    @Test
    fun aSourceWithNothingFinishesEmpty() = runBlocking {
        var chunks = 0
        PushedChunks.read(start = { _, finish -> finish(null); PushedChunks.Cancel {} }, onChunk = { chunks++ })
        assertEquals(0, chunks)
    }
}
