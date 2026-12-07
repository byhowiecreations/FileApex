package com.fileapex.data.bulletin

/** Which peer posts a device stores, sends on pairing, and alerts for. Age is the post's own timestamp, never its arrival time. */
object BulletinIngestPolicy {
    /** A post past the retention horizon would be pruned again at once, so it is acknowledged but not stored. */
    fun storesPeerPost(timestamp: Long, pinned: Boolean, nowMs: Long): Boolean =
        pinned || timestamp >= nowMs - BulletinBoardPolicy.RETENTION_HORIZON_MS

    fun sendsOnPairing(timestamp: Long, pinned: Boolean, nowMs: Long): Boolean = storesPeerPost(timestamp, pinned, nowMs)

    /** Only a post newer than everything already on the board is news; older gap fillers arrive silently. */
    fun notifies(timestamp: Long, newestOnBoard: Long): Boolean = timestamp > newestOnBoard

    /** A post written before this device joined the cluster is history for it, however and whenever it arrives. */
    fun isHistory(timestamp: Long, joinedAt: Long): Boolean = joinedAt > 0L && timestamp < joinedAt
}
