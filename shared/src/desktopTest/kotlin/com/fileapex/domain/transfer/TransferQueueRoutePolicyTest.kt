package com.fileapex.domain.transfer

import com.fileapex.domain.presence.PeerRouteResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferQueueRoutePolicyTest {
    @Test
    fun aRowNeverTriedYetIsTheUsersOwnSendAndMayProbeAnOfflinePeer() {
        assertTrue(TransferQueueRoutePolicy.mayProbeOfflinePeer(lastAttemptEpochMs = 0L))
    }

    @Test
    fun aRowThatAlreadyFailedWaitsForThePeerToComeOnline() {
        assertFalse(TransferQueueRoutePolicy.mayProbeOfflinePeer(lastAttemptEpochMs = 1_760_000_000_000L))
    }

    @Test
    fun anUnreachablePeerWithNoDriveAccountJustWaitsForTheNetwork() {
        assertFalse(TransferQueueRoutePolicy.shouldAttempt(routableCount = 0, unreachableCount = 1, driveAccountLinked = false))
    }

    @Test
    fun anUnreachablePeerWithADriveAccountMayGoThroughDrive() {
        assertTrue(TransferQueueRoutePolicy.shouldAttempt(routableCount = 0, unreachableCount = 1, driveAccountLinked = true))
    }

    @Test
    fun aReachablePeerIsAlwaysAttempted() {
        assertTrue(TransferQueueRoutePolicy.shouldAttempt(routableCount = 1, unreachableCount = 0, driveAccountLinked = false))
        assertTrue(TransferQueueRoutePolicy.shouldAttempt(routableCount = 1, unreachableCount = 2, driveAccountLinked = false))
    }

    @Test
    fun nothingPendingIsNeverAttempted() {
        assertFalse(TransferQueueRoutePolicy.shouldAttempt(routableCount = 0, unreachableCount = 0, driveAccountLinked = true))
    }

    @Test
    fun aSendCutOffOnADirectRouteIsTriedAgainOnceThatRouteIsAllowedAgain() {
        val wait = TransferQueueRoutePolicy.retryDelayMs(stillPending = listOf("phone"), unreachable = setOf("phone"), offLan = emptyList(), waitingDriveGrant = false)
        assertTrue("a retry inside the skip window finds no route and is lost", wait!! > PeerRouteResolver.FAILED_ROUTE_TTL_MS)
        assertTrue(wait < PeerRouteResolver.FAILED_ROUTE_TTL_MS + 10_000L)
    }

    @Test
    fun aSendTheOtherDeviceRefusedIsNotRepeatedOnATimer() {
        assertNull(TransferQueueRoutePolicy.retryDelayMs(listOf("phone"), unreachable = emptySet(), offLan = emptyList(), waitingDriveGrant = false))
        assertNull(TransferQueueRoutePolicy.retryDelayMs(listOf("mac"), unreachable = setOf("phone"), offLan = emptyList(), waitingDriveGrant = false))
    }

    @Test
    fun aDriveSendIsRetriedUnlessItWaitsForTheGrant() {
        assertEquals(30_000L, TransferQueueRoutePolicy.retryDelayMs(listOf("far"), unreachable = emptySet(), offLan = listOf("far"), waitingDriveGrant = false))
        assertNull(TransferQueueRoutePolicy.retryDelayMs(listOf("far"), unreachable = emptySet(), offLan = listOf("far"), waitingDriveGrant = true))
    }
}
