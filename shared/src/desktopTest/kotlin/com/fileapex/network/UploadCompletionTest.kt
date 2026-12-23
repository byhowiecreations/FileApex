package com.fileapex.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UploadCompletionTest {
    private fun ok(status: Int) = PeerBoundHttpResponse(status, "")
    private val covered = SegmentStateResponse(complete = false, ranges = listOf(ByteSpan(0, 10)))
    private val gone = PeerUnreachableException("gone")

    @Test
    fun theReceiversHashingTimeIsPartOfTheWaitAndGrowsWithTheFile() {
        val small = UploadCompletion.timeoutMs(0L)
        val phoneFile = UploadCompletion.timeoutMs(141_023_334L)
        val huge = UploadCompletion.timeoutMs(10L * 1024 * 1024 * 1024)
        assertEquals(FileApexClient.PEER_REQUEST_TIMEOUT_MS, small)
        assertTrue("141 MB must wait longer than 15 s: $phoneFile", phoneFile > 2 * FileApexClient.PEER_REQUEST_TIMEOUT_MS)
        assertTrue(huge > phoneFile)
    }

    @Test
    fun aCreatedAnswerFinishesTheUploadWithoutAskingForState() = runBlocking {
        var asked = false
        val done = UploadCompletion.finish(post = { ok(201) }, state = { asked = true; covered })
        assertTrue(done)
        assertFalse(asked)
    }

    @Test
    fun missingSegmentsAskForAnotherRound() = runBlocking {
        assertFalse(UploadCompletion.finish(post = { ok(409) }, state = { covered }))
    }

    @Test
    fun aTimeoutAfterTheReceiverFinishedCountsAsDone() = runBlocking {
        val done = UploadCompletion.finish(post = { throw gone }, state = { SegmentStateResponse(complete = true) })
        assertTrue(done)
    }

    @Test
    fun aTimeoutWhileTheReceiverStillWorksAsksForAnotherRound() = runBlocking {
        assertFalse(UploadCompletion.finish(post = { throw gone }, state = { covered }))
    }

    @Test
    fun aTimeoutWithTheReceiverGoneStaysAnUnreachableFailure() = runBlocking {
        try {
            UploadCompletion.finish(post = { throw gone }, state = { throw PeerUnreachableException("still gone") })
            fail("expected the original failure")
        } catch (error: PeerUnreachableException) {
            assertEquals("gone", error.message)
        }
    }

    @Test
    fun otherAnswersFail() = runBlocking {
        for (status in listOf(403, 400, 500)) {
            try {
                UploadCompletion.finish(post = { ok(status) }, state = { covered })
                fail("status $status must fail")
            } catch (_: IllegalStateException) {
            }
        }
    }
}
