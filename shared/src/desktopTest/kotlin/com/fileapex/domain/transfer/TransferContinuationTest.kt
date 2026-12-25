package com.fileapex.domain.transfer

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A transfer started on the iPhone goes on, and shows on its Lock Screen, after the owner leaves the app. */
class TransferContinuationTest {
    private val events = CopyOnWriteArrayList<String>()
    private val transfers = MutableStateFlow<ContinuedTransfer?>(null)
    private var accepted = true
    private var inFront = true
    private var allMoved = true
    private var expire: () -> Unit = {}
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val presenter = object : ContinuedTransferPresenter {
        override fun begin(title: String, detail: String, onExpired: () -> Unit): Boolean {
            events += "begin $title"
            expire = onExpired
            return accepted
        }
        override fun update(title: String, detail: String, fraction: Float) { events += "update $title $detail ${(fraction * 100).toInt()}" }
        override fun finish(completed: Boolean) { events += "finish $completed" }
    }
    private val continuation = TransferContinuation(
        transfers, presenter, inFront = { inFront }, completed = { allMoved },
        cancelTransfer = { events += "cancel"; transfers.value = null },
        beforeLettingGo = { events += "goodbye" },
        updateEveryMs = 1, nextTransferWithinMs = 80
    )

    @After
    fun tearDown() = scope.cancel()

    private fun transfer(name: String, percent: Int) = ContinuedTransfer(name, "$percent%", percent / 100f)

    private fun waitFor(event: String) = runBlocking { withTimeout(5_000) { while (event !in events) yield() } }

    private fun show(name: String, percent: Int) {
        transfers.value = transfer(name, percent)
        waitFor("update $name $percent% $percent")
    }

    @Test
    fun aTransferIsShownFollowedAndFinished() {
        continuation.start(scope)
        show("a.mp4", 10)
        assertTrue(continuation.running)
        show("a.mp4", 100)
        transfers.value = null
        waitFor("finish true")
        assertEquals(listOf("begin a.mp4", "update a.mp4 10% 10", "update a.mp4 100% 100", "goodbye", "finish true"), events)
        assertFalse(continuation.running)
    }

    @Test
    fun oneThatStoppedShortIsNotCalledComplete() {
        allMoved = false
        continuation.start(scope)
        show("a.mp4", 40)
        transfers.value = null
        waitFor("finish false")
    }

    @Test
    fun theNextFileOfTheQueueStaysInTheSameActivity() {
        continuation.start(scope)
        show("a.mp4", 100)
        transfers.value = null
        inFront = false
        show("b.mp4", 50)
        assertEquals(1, events.count { it.startsWith("begin") })
        assertEquals(0, events.count { it.startsWith("finish") })
    }

    @Test
    fun nothingIsStartedWhileTheAppIsNotInFront() {
        inFront = false
        continuation.start(scope)
        transfers.value = transfer("a.mp4", 10)
        runBlocking { kotlinx.coroutines.delay(60) }
        assertEquals(emptyList<String>(), events)
        assertFalse(continuation.running)
    }

    @Test
    fun aRefusalIsAskedOnlyOncePerTransfer() {
        accepted = false
        continuation.start(scope)
        transfers.value = transfer("a.mp4", 10)
        waitFor("begin a.mp4")
        transfers.value = transfer("a.mp4", 20)
        runBlocking { kotlinx.coroutines.delay(60) }
        assertEquals(listOf("begin a.mp4"), events)
        assertFalse(continuation.running)
        transfers.value = null
        runBlocking { kotlinx.coroutines.delay(200) }
        accepted = true
        show("b.mp4", 10)
    }

    @Test
    fun stoppingItOnTheLockScreenCancelsTheTransfer() {
        continuation.start(scope)
        show("a.mp4", 30)
        inFront = false
        expire()
        waitFor("finish false")
        assertEquals(listOf("cancel", "goodbye", "finish false"), events.takeLast(3))
        assertFalse(continuation.running)
    }

    @Test
    fun theSystemEndingItWhileTheAppIsOpenLeavesTheTransferAlone() {
        continuation.start(scope)
        show("a.mp4", 30)
        expire()
        waitFor("finish false")
        assertFalse("cancel" in events)
    }

    @Test
    fun onlyATransferStartedOnThisDeviceIsShown() {
        val stats = LiveTransferStats(isActive = true, startedHere = true, currentFileName = "a.mp4", destinationDeviceName = "Mac", sentBytes = 430, totalBytes = 1_000, progress = 0.43f, speedFormatted = "12 MB/s")
        assertEquals(ContinuedTransfer("a.mp4", "Mac • 43% • 12 MB/s", 0.43f), continuedTransfer(stats, queueCount = 0, enabled = true))
        assertNull(continuedTransfer(stats.copy(startedHere = false), 0, true))
        assertNull(continuedTransfer(stats.copy(isActive = false), 0, true))
        assertNull(continuedTransfer(stats, 0, enabled = false))
    }

    /** The guard's last word on a batch: a file that broke off and was sent again counts once, one that never arrived does not. */
    @Test
    fun aBatchIsCompleteOnlyWhenEveryFileArrived() {
        TransferActivityGuard.reset()
        try {
            fun send(sent: Long) {
                TransferActivityGuard.beginTransfer(fileName = "a", streamKey = "a")
                TransferActivityGuard.updateProgress(sent, 100, streamKey = "a")
                TransferActivityGuard.endTransfer(streamKey = "a")
            }
            TransferActivityGuard.beginTransfer()
            TransferActivityGuard.addBatchBytes(100)
            send(40)
            send(100)
            TransferActivityGuard.endTransfer()
            assertTrue(TransferActivityGuard.statsFlow.value.lastBatchCompleted)
            TransferActivityGuard.registerCancelable(kotlinx.coroutines.Job()).invoke()
            assertTrue(TransferActivityGuard.statsFlow.value.lastBatchCompleted)
            TransferActivityGuard.addBatchBytes(200)
            send(100)
            assertFalse(TransferActivityGuard.statsFlow.value.lastBatchCompleted)
            send(40)
            assertFalse(TransferActivityGuard.statsFlow.value.lastBatchCompleted)
        } finally {
            TransferActivityGuard.reset()
        }
    }

    @Test
    fun aFileSentToThisDeviceIsNotStartedHere() {
        TransferActivityGuard.reset()
        try {
            TransferActivityGuard.beginTransfer(fileName = "in.mp4", streamKey = "in", isReceive = true, startedByPeer = true)
            assertFalse(TransferActivityGuard.statsFlow.value.startedHere)
            TransferActivityGuard.beginTransfer(fileName = "download.mp4", streamKey = "down", isReceive = true)
            assertTrue(TransferActivityGuard.statsFlow.value.startedHere)
        } finally {
            TransferActivityGuard.reset()
        }
    }
}
