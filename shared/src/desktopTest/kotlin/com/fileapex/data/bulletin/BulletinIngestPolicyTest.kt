package com.fileapex.data.bulletin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinIngestPolicyTest {
    private val now = 200L * DAY
    private val horizon = BulletinBoardPolicy.RETENTION_HORIZON_MS

    @Test
    fun aPeerPostPastTheRetentionHorizonIsNotStored() {
        assertFalse(BulletinIngestPolicy.storesPeerPost(timestamp = now - horizon - 1, pinned = false, nowMs = now))
    }

    @Test
    fun aPeerPostInsideTheHorizonIsStored() {
        assertTrue(BulletinIngestPolicy.storesPeerPost(timestamp = now - horizon, pinned = false, nowMs = now))
        assertTrue(BulletinIngestPolicy.storesPeerPost(timestamp = now, pinned = false, nowMs = now))
    }

    @Test
    fun aPinnedPostIsStoredWhateverItsAge() {
        assertTrue(BulletinIngestPolicy.storesPeerPost(timestamp = 1L, pinned = true, nowMs = now))
    }

    @Test
    fun theSamePostsThePairingPushSendsFollowTheSameHorizon() {
        assertFalse(BulletinIngestPolicy.sendsOnPairing(timestamp = now - horizon - 1, pinned = false, nowMs = now))
        assertTrue(BulletinIngestPolicy.sendsOnPairing(timestamp = now - 1, pinned = false, nowMs = now))
        assertTrue(BulletinIngestPolicy.sendsOnPairing(timestamp = 1L, pinned = true, nowMs = now))
    }

    @Test
    fun onlyAPostNewerThanTheNewestOnTheBoardNotifies() {
        assertTrue(BulletinIngestPolicy.notifies(timestamp = 501, newestOnBoard = 500))
        assertFalse(BulletinIngestPolicy.notifies(timestamp = 500, newestOnBoard = 500))
        assertFalse(BulletinIngestPolicy.notifies(timestamp = 100, newestOnBoard = 500))
    }

    @Test
    fun anEmptyBoardLeavesTheDecisionToTheBackfillWindow() {
        assertTrue(BulletinIngestPolicy.notifies(timestamp = 1, newestOnBoard = 0))
    }

    @Test
    fun aPostWrittenBeforeThisDeviceJoinedIsHistoryAndNeverAlerts() {
        assertTrue(BulletinIngestPolicy.isHistory(timestamp = 99, joinedAt = 100))
        assertFalse(BulletinIngestPolicy.isHistory(timestamp = 100, joinedAt = 100))
        assertFalse(BulletinIngestPolicy.isHistory(timestamp = 101, joinedAt = 100))
    }

    @Test
    fun anUnknownJoinTimeNeverMakesAnythingHistory() {
        assertFalse(BulletinIngestPolicy.isHistory(timestamp = 1, joinedAt = 0))
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}
