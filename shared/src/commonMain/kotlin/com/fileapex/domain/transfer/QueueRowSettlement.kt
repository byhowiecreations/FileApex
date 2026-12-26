package com.fileapex.domain.transfer

import com.fileapex.data.db.PendingTransferDao
import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus
import com.fileapex.data.db.QueuedTransferSourceKind
import com.fileapex.domain.transfer.QueuedTransferSources.toSnapshot
import com.fileapex.platform.generateDeviceId
import com.fileapex.util.TimeUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Writes back what an attempt left to do. Devices nobody reached keep the row with all its files; a device that got a
 * part or refused gets a row of its own with only what it misses, so no file is lost and none is sent to it twice.
 */
internal class QueueRowSettlement(
    private val dao: PendingTransferDao,
    private val refusals: QueueRefusals,
    private val deviceNames: suspend (List<String>) -> List<String>
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Returns what moved to a new row; parts sent under the old one can no longer be resumed. The new rows are written first, so a crash in between loses nothing. */
    suspend fun settle(entity: PendingTransferEntity, startedAt: Long, waitingIds: List<String>, waitingError: String?, left: List<QueueRemainder>): List<QueueRemainder> {
        val keepsRow = if (waitingIds.isEmpty()) left.first() else null
        val moved = left.filter { it !== keepsRow }
        for (remainder in moved) dao.upsert(rowOf(entity.copy(id = generateDeviceId()), startedAt, remainder))
        if (keepsRow != null) {
            dao.upsert(rowOf(entity, startedAt, keepsRow))
        } else {
            val summary = QueuedTransferSources.sourceSummaryFromEntity(entity)
            dao.upsert(
                entity.copy(
                    status = PendingTransferStatus.Queued.name,
                    pendingDeviceIdsJson = json.encodeToString(waitingIds),
                    displayLabel = QueuedTransferSources.buildDisplayLabel(summary, deviceNames(waitingIds)),
                    lastError = waitingError,
                    lastAttemptEpochMs = startedAt,
                    attemptCount = entity.attemptCount + 1
                )
            )
        }
        return moved
    }

    private suspend fun rowOf(entity: PendingTransferEntity, startedAt: Long, left: QueueRemainder): PendingTransferEntity {
        val stops = when (left.ending) {
            QueueRemainder.Ending.CancelledByReceiver -> true
            QueueRemainder.Ending.Refused -> refusals.refused(entity.id, left.someArrived)
            QueueRemainder.Ending.Unreachable -> false
        }
        return entity.copy(
            status = if (stops) PendingTransferStatus.Paused.name else PendingTransferStatus.Queued.name,
            sourceKind = QueuedTransferSourceKind.Sources.name,
            sourceJson = json.encodeToString(left.missing.map { it.toSnapshot() }),
            pendingDeviceIdsJson = json.encodeToString(listOf(left.deviceId)),
            displayLabel = QueuedTransferSources.buildDisplayLabel(QueuedTransferSources.fileSummary(left.missing), deviceNames(listOf(left.deviceId))),
            lastError = if (left.ending == QueueRemainder.Ending.CancelledByReceiver) QueueErrors.RECEIVER_CANCELLED else left.reason,
            // The pause after a refusal counts from its end. For the others the start counts: a device that came back during the attempt is news.
            lastAttemptEpochMs = if (left.ending == QueueRemainder.Ending.Refused) TimeUtils.now() else startedAt,
            attemptCount = entity.attemptCount + 1
        )
    }
}
