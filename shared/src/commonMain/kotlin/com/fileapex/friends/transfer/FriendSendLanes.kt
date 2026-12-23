package com.fileapex.friends.transfer

import com.fileapex.io.length
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.network.TransferRuntime
import com.fileapex.platform.isTransferLowPowerMode

/**
 * How many files go to one friend at the same time: up to [maxLanes], but only one file of [largeBytes] or more at once,
 * so a big file keeps the link while small ones go alongside it (the same rule as the paired-device scheduler).
 * While the device saves power at most [LOW_POWER_LANES] lanes start; lanes already running are left alone.
 */
class FriendSendLanes(
    private val queue: FriendsSendQueue,
    private val maxLanes: Int = MAX_LANES,
    private val largeBytes: Long = TransferRuntime.LARGE_FILE_THRESHOLD_BYTES,
    private val lowPower: () -> Boolean = ::isTransferLowPowerMode
) {
    private val monitor = Lock()
    private val lanes = HashMap<String, Int>()
    private val largeInFlight = HashSet<String>()

    /** After the queue grew: how many new lanes to start for [friendKey]. */
    fun lanesToStart(friendKey: String): Int {
        monitor.withLock {
            val active = lanes[friendKey] ?: 0
            val limit = if (lowPower()) minOf(maxLanes, LOW_POWER_LANES) else maxLanes
            val n = minOf(limit - active, queue.idsFor(friendKey).size).coerceAtLeast(0)
            if (n > 0) lanes[friendKey] = active + n
            return n
        }
    }

    /** The next file for a lane, or null when the lane should end. */
    fun next(friendKey: String): FriendsSendQueue.Item? {
        monitor.withLock {
            val item = queue.take(friendKey, skipLarge = friendKey in largeInFlight, largeBytes = largeBytes)
            if (item == null) {
                val left = (lanes[friendKey] ?: 1) - 1
                if (left <= 0) lanes.remove(friendKey) else lanes[friendKey] = left
                return null
            }
            if (item.file.length() >= largeBytes) largeInFlight += friendKey
            return item
        }
    }

    fun finished(friendKey: String, item: FriendsSendQueue.Item) {
        monitor.withLock {
            if (item.file.length() >= largeBytes) largeInFlight -= friendKey
        }
    }

    companion object {
        const val MAX_LANES = 4
        const val LOW_POWER_LANES = 2
    }
}
