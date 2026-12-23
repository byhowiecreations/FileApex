package com.fileapex.domain.transfer

import com.fileapex.domain.presence.PeerRouteResolver

/**
 * A queued row's first attempt is the user's own send (or their retry, which resets the attempt time), so it may
 * try a peer that shows offline. Later attempts are background retries: they wait for the peer to come online.
 */
object TransferQueueRoutePolicy {
    const val DRIVE_RETRY_MS = 30_000L

    /** A failed route is skipped for a while and signals of the peer's return in that window find no route, so the retry waits it out. */
    private const val DIRECT_RETRY_MS = PeerRouteResolver.FAILED_ROUTE_TTL_MS + 1_000L

    fun mayProbeOfflinePeer(lastAttemptEpochMs: Long): Boolean = lastAttemptEpochMs == 0L

    /** Peers with no direct route go through Google Drive only when the user set it up; otherwise they wait for the network. */
    fun shouldAttempt(routableCount: Int, unreachableCount: Int, driveAccountLinked: Boolean): Boolean =
        routableCount > 0 || (unreachableCount > 0 && driveAccountLinked)

    /**
     * When to look at a row again by itself after an attempt; null leaves it to the next presence change. Only a lost
     * connection is repeated: the retry sends nothing unless the peer is online, and one that finds it offline ends there.
     */
    fun retryDelayMs(stillPending: List<String>, unreachable: Set<String>, offLan: List<String>, waitingDriveGrant: Boolean): Long? = when {
        !waitingDriveGrant && offLan.any { it in stillPending } -> DRIVE_RETRY_MS
        stillPending.any { it in unreachable } -> DIRECT_RETRY_MS
        else -> null
    }
}
