package com.fileapex.domain.transfer

import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus

/** Tells the receivers of a queue row that is gone for good to drop what arrived of it. */
internal class AbandonedQueueRow(
    private val reachable: suspend (List<String>) -> List<MultiCopyDeviceOption>,
    private val discard: suspend (List<MultiCopySource>, List<MultiCopyDeviceOption>, String) -> Unit
) {
    suspend fun tellReceivers(row: PendingTransferEntity, sources: List<MultiCopySource>, waitingDeviceIds: List<String>) {
        val everStarted = row.attemptCount > 0 || row.status == PendingTransferStatus.Sending.name
        if (!everStarted || sources.isEmpty() || waitingDeviceIds.isEmpty()) return
        val devices = reachable(waitingDeviceIds)
        if (devices.isNotEmpty()) discard(sources, devices, row.id)
    }
}
