package com.fileapex.domain.transfer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A device that answers and keeps refusing is asked again with a pause, and not for ever. */
class QueueRefusalsTest {
    private var now = 1_000_000L
    private val refusals = QueueRefusals { now }

    @Test fun aRefusedRowWaitsBeforeTheNextTry() {
        refusals.refused("row", someArrived = false)
        assertTrue(refusals.mustWait("row", lastAttemptEpochMs = now))
        now += QueueRefusals.RETRY_MS
        assertFalse(refusals.mustWait("row", lastAttemptEpochMs = now - QueueRefusals.RETRY_MS))
        assertFalse(refusals.mustWait("other", lastAttemptEpochMs = now))
    }

    @Test fun theThirdRefusalInARowStopsIt() {
        assertFalse(refusals.refused("row", someArrived = false))
        assertFalse(refusals.refused("row", someArrived = false))
        assertTrue(refusals.refused("row", someArrived = false))
    }

    @Test fun aFileThatArrivedStartsTheCountAgain() {
        refusals.refused("row", someArrived = false)
        refusals.refused("row", someArrived = false)
        assertFalse(refusals.refused("row", someArrived = true))
        assertFalse(refusals.refused("row", someArrived = false))
        assertTrue(refusals.refused("row", someArrived = false))
    }

    @Test fun retryNowStartsTheCountAgainAndDoesNotWait() {
        refusals.refused("row", someArrived = false)
        refusals.refused("row", someArrived = false)
        assertFalse(refusals.mustWait("row", lastAttemptEpochMs = 0L))
        assertFalse(refusals.refused("row", someArrived = false))
    }
}
