package com.fileapex.domain.transfer

import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PeerTransferStatus(val wireValue: String) {
    Active("active"),
    Completed("completed"),
    Cancelled("cancelled"),
    Unknown("unknown");

    val isTerminal: Boolean get() = this == Completed || this == Cancelled

    companion object {
        fun fromWire(raw: String?): PeerTransferStatus =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: Unknown
    }
}

sealed class PeerTransferProbeResult {
    data class Reached(val status: PeerTransferStatus) : PeerTransferProbeResult()
    data object OfflineOrUnreachable : PeerTransferProbeResult()
}

data class ActivePeerTransfer(
    val streamKey: String,
    val transactionId: String,
    val deviceId: String,
    val host: String,
    val port: Int,
    val ownerId: String = ""
)

data class SilentPeerTransfer(val transfer: ActivePeerTransfer, val silentMs: Long)

data class TransferStallAlert(
    val transactionId: String,
    val deviceId: String,
    val silentMs: Long,
    val peerStatus: PeerTransferStatus
)

sealed class WatchdogDecision {
    data object Healthy : WatchdogDecision()
    data object WaitingOffline : WatchdogDecision()
    data class ReconcileTerminal(
        val transfer: ActivePeerTransfer,
        val status: PeerTransferStatus
    ) : WatchdogDecision()
    data class InternalStall(val alert: TransferStallAlert) : WatchdogDecision()
}

/**
 * Single owner for transfer stall detection and peer state reconciliation.
 * Runs only while a transfer is active (zero idle CPU/battery), separates offline/slow links
 * from genuine internal stalls, and resolves one-sided peer cancellations or completions.
 */
class TransferStallWatchdog(
    private val stallThresholdMs: Long = DEFAULT_STALL_THRESHOLD_MS,
    private val tickIntervalMs: Long = DEFAULT_TICK_INTERVAL_MS,
    private val requiredStallProbes: Int = DEFAULT_REQUIRED_STALL_PROBES,
    private val isNetworkAvailable: () -> Boolean,
    private val probePeer: suspend (ActivePeerTransfer) -> PeerTransferProbeResult
) {
    private val _stallAlertFlow = MutableStateFlow<TransferStallAlert?>(null)
    val stallAlertFlow: StateFlow<TransferStallAlert?> = _stallAlertFlow.asStateFlow()

    private var consecutiveStallProbes = 0
    private var watcherJob: Job? = null
    private var activeTickJob: Job? = null

    fun ensureStarted(
        scope: CoroutineScope,
        onReconcileTerminal: (ActivePeerTransfer, PeerTransferStatus) -> Unit = { transfer, status ->
            TransferActivityGuard.settlePeerTransfer(transfer.streamKey, status)
        }
    ) {
        if (watcherJob?.isActive == true) return
        watcherJob = scope.launch {
            TransferActivityGuard.statsFlow
                .map { it.isActive }
                .distinctUntilChanged()
                .collect { active ->
                    activeTickJob?.cancel()
                    activeTickJob = null
                    reset()
                    if (active) {
                        activeTickJob = launch {
                            while (isActive) {
                                delay(tickIntervalMs)
                                val silent = TransferActivityGuard.silentPeerTransfers(stallThresholdMs)
                                val decision = withContext(Dispatchers.IO) {
                                    evaluateTick(silent.maxOfOrNull { it.silentMs } ?: 0L, silent.map { it.transfer })
                                }
                                if (decision is WatchdogDecision.ReconcileTerminal) {
                                    onReconcileTerminal(decision.transfer, decision.status)
                                }
                            }
                        }
                    }
                }
        }
    }

    fun reset() {
        consecutiveStallProbes = 0
        _stallAlertFlow.value = null
    }

    suspend fun evaluateTick(
        silentMs: Long,
        activeTransfers: List<ActivePeerTransfer>
    ): WatchdogDecision {
        if (silentMs < stallThresholdMs || activeTransfers.isEmpty()) {
            reset()
            return WatchdogDecision.Healthy
        }
        if (!isNetworkAvailable()) {
            reset()
            return WatchdogDecision.WaitingOffline
        }
        var firstReachableStall: Pair<ActivePeerTransfer, PeerTransferStatus>? = null
        var sawUnreachable = false
        for (transfer in activeTransfers) {
            val result = cancellableCatching("TransferStallWatchdog probePeer") {
                probePeer(transfer)
            }.getOrElse { PeerTransferProbeResult.OfflineOrUnreachable }
            when (result) {
                is PeerTransferProbeResult.Reached -> {
                    if (result.status.isTerminal) {
                        reset()
                        return WatchdogDecision.ReconcileTerminal(transfer, result.status)
                    }
                    if (firstReachableStall == null) {
                        firstReachableStall = transfer to result.status
                    }
                }
                PeerTransferProbeResult.OfflineOrUnreachable -> {
                    sawUnreachable = true
                }
            }
        }
        val stalled = firstReachableStall
        if (stalled == null) {
            reset()
            return if (sawUnreachable) WatchdogDecision.WaitingOffline else WatchdogDecision.Healthy
        }
        consecutiveStallProbes += 1
        if (consecutiveStallProbes >= requiredStallProbes) {
            val alert = TransferStallAlert(
                transactionId = stalled.first.transactionId,
                deviceId = stalled.first.deviceId,
                silentMs = silentMs,
                peerStatus = stalled.second
            )
            _stallAlertFlow.value = alert
            return WatchdogDecision.InternalStall(alert)
        }
        return WatchdogDecision.Healthy
    }

    companion object {
        const val DEFAULT_STALL_THRESHOLD_MS = 30_000L
        const val DEFAULT_TICK_INTERVAL_MS = 5_000L
        const val DEFAULT_REQUIRED_STALL_PROBES = 2
    }
}
