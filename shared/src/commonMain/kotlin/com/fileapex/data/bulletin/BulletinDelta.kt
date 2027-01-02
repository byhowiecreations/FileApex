package com.fileapex.data.bulletin

/**
 * Bulletin changes since a cursor, for a device that was away. Online peers get live pushes; an offline peer
 * pulls what it missed from one online peer when it returns. Deletes travel as tombstones.
 */
object BulletinDelta {
    const val TOMBSTONE_RETENTION_MS = 30L * 24 * 60 * 60 * 1000
    const val PAGE_LIMIT = 200

    /** Picture previews make posts large. On a slow link a long answer is cut off and starts over, a shorter one moves the cursor. */
    const val PAGE_MAX_CHARS = 2 * 1024 * 1024

    data class Change(val timeMs: Long, val item: BulletinSyncItem)

    data class Page(val items: List<BulletinSyncItem>, val cursor: Long, val more: Boolean)

    /** A cursor older than the tombstone retention may have missed deletes whose tombstones are gone: send everything. */
    fun isStale(since: Long, nowMs: Long): Boolean = since > 0L && nowMs - since > TOMBSTONE_RETENTION_MS

    fun page(changes: List<Change>, since: Long, limit: Int = PAGE_LIMIT): Page {
        val ordered = changes.sortedBy { it.timeMs }
        var chars = 0L
        val sent = ordered.take(limit).takeWhile { change ->
            val first = chars == 0L
            chars += change.item.body.length
            first || chars <= PAGE_MAX_CHARS
        }
        if (sent.isEmpty()) return Page(emptyList(), since, false)
        val more = ordered.size > sent.size
        var cursor = sent.last().timeMs
        // A whole page at one instant would repeat for ever; step past it so the next request moves on.
        if (more && cursor <= since) cursor = since + 1
        return Page(sent.map { it.item }, cursor, more)
    }

    /** 0.19.1 added the delta endpoint; older builds, a blank version and Docker nodes do not have it. */
    fun supportedBy(clientVersion: String, clientVersionCode: Int): Boolean {
        val code = if (clientVersionCode >= 1_000_000) clientVersionCode % 1000 else clientVersionCode
        if (code >= MIN_VERSION_CODE) return true
        val match = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)").find(clientVersion.trim()) ?: return false
        val (major, minor, patch) = match.destructured
        val m = major.toInt()
        val n = minor.toInt()
        return m > 0 || n > 19 || (n == 19 && patch.toInt() >= 1)
    }

    /** Offline peers that can pull get nothing queued; older builds cannot pull, so their outbox stays. */
    fun queueForPeer(supportsDelta: Boolean, isOnline: Boolean): Boolean = isOnline || !supportsDelta

    enum class PullAction { Skip, Pull, Adopt }

    /**
     * What a peer's advertised version means for this device. A device that has never pulled anyone is the newcomer: its
     * first pull is a backfill. One that already holds the board has been told everything the new peer got through the
     * live pushes, so the peer's older history is not news: it starts from the peer's current version instead.
     */
    fun pullAction(peerVersion: Long, cursor: Long, backfilled: Boolean): PullAction = when {
        peerVersion <= cursor -> PullAction.Skip
        cursor == 0L && backfilled -> PullAction.Adopt
        else -> PullAction.Pull
    }

    /**
     * A device that has never pulled from this one joined with an empty board: it gets the live posts and nothing about
     * deleted ones. A stale or reset cursor is not this: that device may still hold posts that were deleted since.
     */
    fun isFirstPull(since: Long): Boolean = since <= 0L

    /** The cursor is ahead of anything the peer has (its database was reset): start over with a full snapshot. */
    fun isSnapshot(since: Long, latestChange: Long, nowMs: Long): Boolean =
        since <= 0L || isStale(since, nowMs) || since > latestChange

    private const val MIN_VERSION_CODE = 207
}
