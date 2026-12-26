package com.fileapex.domain.transfer

import com.fileapex.domain.transfer.QueueRemainder.Ending
import kotlinx.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueAttemptTest {
    private val sources = listOf("a", "b").map { MultiCopySource.Local(it, 1L, "/$it") }

    private fun result(name: String, ok: Set<String>, failed: Map<String, String> = emptyMap(), away: Set<String> = emptySet(), cancelled: Set<String> = emptySet()) =
        MultiCopyResult(name, ok, failed, away, cancelled)

    @Test fun onlyADeviceThatGotEveryFileIsServed() {
        val attempt = QueueAttempt.of(sources, listOf(result("a", setOf("x", "y")), result("b", setOf("x"), mapOf("y" to "no"))), listOf("x", "y"))
        assertEquals(setOf("x"), attempt.delivered)
        val left = attempt.remainders.single()
        assertEquals("y" to listOf("b"), left.deviceId to left.missing.map { it.fileName })
        assertEquals("b: no", left.reason)
        assertEquals(Ending.Refused, left.ending)
        assertTrue(left.someArrived)
    }

    @Test fun aDeviceNobodyReachedJustWaits() {
        val gone = mapOf("x" to "gone")
        val left = QueueAttempt.of(sources, listOf(result("a", emptySet(), gone, setOf("x")), result("b", emptySet(), gone, setOf("x"))), listOf("x")).remainders.single()
        assertTrue(left.justWaits)
        assertEquals(sources, left.missing)
    }

    @Test fun aCancelOnTheReceiverIsKeptApartFromARefusal() {
        val left = QueueAttempt.of(sources, listOf(result("a", setOf("x")), result("b", emptySet(), mapOf("x" to "stop"), cancelled = setOf("x"))), listOf("x")).remainders.single()
        assertEquals(Ending.CancelledByReceiver, left.ending)
        assertFalse(left.justWaits)
    }

    @Test fun anUnreadableFolderNeverShowsTheRawError() {
        val folder = MultiCopySource.Local("Album", 0L, "/Album", isDirectory = true, listingError = IOException("List failed: 10.0.0.5:8080/Album"))
        val left = QueueAttempt.of(listOf(folder), listOf(result("Album", emptySet(), mapOf("x" to "List failed: 10.0.0.5:8080/Album"))), listOf("x")).remainders.single()
        assertFalse(left.reason, left.reason.contains("10.0.0.5"))
    }
}
