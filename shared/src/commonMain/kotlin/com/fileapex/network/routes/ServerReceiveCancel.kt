package com.fileapex.network.routes

import com.fileapex.network.RangeLedger
import com.fileapex.network.ReceiverCancelRegistry
import com.fileapex.network.SocketFileStreamer
import com.fileapex.domain.transfer.TransferActivityGuard
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Runs an inbound body write so the receiving user can cancel it from the live banner or queue.
 * Returns null when the user cancelled (the key is then remembered so the sender stops retrying).
 */
internal suspend fun <T> receiveCancelable(cancelKey: String, block: suspend () -> T): T? {
    val handle = Job(currentCoroutineContext()[Job])
    val unregister = TransferActivityGuard.registerCancelable(handle)
    try {
        return withContext(handle) { block() }
    } catch (cancelled: CancellationException) {
        if (handle.isCancelled && currentCoroutineContext().isActive) {
            ReceiverCancelRegistry.mark(cancelKey)
            return null
        }
        throw cancelled
    } finally {
        unregister()
        handle.complete()
    }
}

internal fun discardCancelledPart(partPath: String) {
    SocketFileStreamer.deleteQuietly(partPath)
    SocketFileStreamer.deleteQuietly(RangeLedger.ledgerPathFor(partPath))
}
