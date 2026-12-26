package com.fileapex.domain.transfer

import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.util.TimeUtils

/** Queue rows whose device answered and did not take the files. They are asked again with a pause and stop when nothing gets through. */
internal class QueueRefusals(private val now: () -> Long = TimeUtils::now) {
    private val inARow = ConcurrentHashMap<String, Int>()

    /** An attempt time of zero is the user's own send or retry, which goes at once and starts the count again. */
    fun mustWait(rowId: String, lastAttemptEpochMs: Long): Boolean {
        if (lastAttemptEpochMs == 0L) inARow.remove(rowId)
        return inARow[rowId] != null && now() - lastAttemptEpochMs < RETRY_MS
    }

    /** True when the row should stop until the user asks for it again. */
    fun refused(rowId: String, someArrived: Boolean): Boolean {
        val count = if (someArrived) 1 else (inARow[rowId] ?: 0) + 1
        inARow[rowId] = count
        return count >= MAX_IN_A_ROW
    }

    fun forget(rowId: String) {
        inARow.remove(rowId)
    }

    companion object {
        const val RETRY_MS = 30_000L
        private const val MAX_IN_A_ROW = 3
    }
}
