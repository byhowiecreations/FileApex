package com.fileapex.domain.transfer

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class TransferStallWatchdogTest {

    private val sampleTransfer = ActivePeerTransfer(
        streamKey = "dev-1|tx-123",
        transactionId = "tx-123",
        deviceId = "dev-1",
        host = "192.168.1.50",
        port = 8081,
        ownerId = "row-1"
    )

    @Test
    fun staysHealthyBeforeStallThresholdWithoutProbing() = runBlocking {
        var probed = 0
        val watchdog = TransferStallWatchdog(
            stallThresholdMs = 30_000L,
            requiredStallProbes = 2,
            isNetworkAvailable = { true },
            probePeer = {
                probed++
                PeerTransferProbeResult.Reached(PeerTransferStatus.Active)
            }
        )
        val decision = watchdog.evaluateTick(
            silentMs = 10_000L,
            activeTransfers = listOf(sampleTransfer)
        )
        assertIs<WatchdogDecision.Healthy>(decision)
        assertEquals(0, probed)
        assertNull(watchdog.stallAlertFlow.value)
    }

    @Test
    fun treatsOfflineNetworkAsWaitingOfflineInsteadOfInternalStall() = runBlocking {
        var probed = 0
        val watchdog = TransferStallWatchdog(
            stallThresholdMs = 30_000L,
            requiredStallProbes = 1,
            isNetworkAvailable = { false },
            probePeer = {
                probed++
                PeerTransferProbeResult.Reached(PeerTransferStatus.Active)
            }
        )
        val decision = watchdog.evaluateTick(
            silentMs = 45_000L,
            activeTransfers = listOf(sampleTransfer)
        )
        assertIs<WatchdogDecision.WaitingOffline>(decision)
        assertEquals(0, probed)
        assertNull(watchdog.stallAlertFlow.value)
    }

    @Test
    fun reconcilesWhenPeerReportsCancelledOrCompleted() = runBlocking {
        val cancelledWatchdog = TransferStallWatchdog(
            stallThresholdMs = 30_000L,
            requiredStallProbes = 2,
            isNetworkAvailable = { true },
            probePeer = { PeerTransferProbeResult.Reached(PeerTransferStatus.Cancelled) }
        )
        val cancelledDecision = cancelledWatchdog.evaluateTick(
            silentMs = 35_000L,
            activeTransfers = listOf(sampleTransfer)
        )
        val reconciledCancel = assertIs<WatchdogDecision.ReconcileTerminal>(cancelledDecision)
        assertEquals(PeerTransferStatus.Cancelled, reconciledCancel.status)
        assertEquals("tx-123", reconciledCancel.transfer.transactionId)

        val completedWatchdog = TransferStallWatchdog(
            stallThresholdMs = 30_000L,
            requiredStallProbes = 2,
            isNetworkAvailable = { true },
            probePeer = { PeerTransferProbeResult.Reached(PeerTransferStatus.Completed) }
        )
        val completedDecision = completedWatchdog.evaluateTick(
            silentMs = 35_000L,
            activeTransfers = listOf(sampleTransfer)
        )
        val reconciledComplete = assertIs<WatchdogDecision.ReconcileTerminal>(completedDecision)
        assertEquals(PeerTransferStatus.Completed, reconciledComplete.status)
    }

    @Test
    fun raisesInternalStallOnlyAfterConsecutiveReachableStalledProbes() = runBlocking {
        val watchdog = TransferStallWatchdog(
            stallThresholdMs = 30_000L,
            requiredStallProbes = 2,
            isNetworkAvailable = { true },
            probePeer = { PeerTransferProbeResult.Reached(PeerTransferStatus.Active) }
        )
        // First probe above threshold warms up stall count without firing prematurely.
        val first = watchdog.evaluateTick(silentMs = 31_000L, activeTransfers = listOf(sampleTransfer))
        assertIs<WatchdogDecision.Healthy>(first)
        assertNull(watchdog.stallAlertFlow.value)

        // Second consecutive probe raises InternalStall.
        val second = watchdog.evaluateTick(silentMs = 36_000L, activeTransfers = listOf(sampleTransfer))
        val stall = assertIs<WatchdogDecision.InternalStall>(second)
        assertEquals("tx-123", stall.alert.transactionId)
        assertEquals(PeerTransferStatus.Active, stall.alert.peerStatus)
        assertEquals(stall.alert, watchdog.stallAlertFlow.value)

        // Once bytes move again, alert clears.
        val recovered = watchdog.evaluateTick(silentMs = 500L, activeTransfers = listOf(sampleTransfer))
        assertIs<WatchdogDecision.Healthy>(recovered)
        assertNull(watchdog.stallAlertFlow.value)
    }

    @Test
    fun unreachablePeerResetsStallCounterAndWaitsOffline() = runBlocking {
        var reachable = true
        val watchdog = TransferStallWatchdog(
            stallThresholdMs = 30_000L,
            requiredStallProbes = 2,
            isNetworkAvailable = { true },
            probePeer = {
                if (reachable) PeerTransferProbeResult.Reached(PeerTransferStatus.Active)
                else PeerTransferProbeResult.OfflineOrUnreachable
            }
        )
        assertIs<WatchdogDecision.Healthy>(watchdog.evaluateTick(31_000L, listOf(sampleTransfer)))
        reachable = false
        assertIs<WatchdogDecision.WaitingOffline>(watchdog.evaluateTick(36_000L, listOf(sampleTransfer)))
        assertNull(watchdog.stallAlertFlow.value)
    }
}
