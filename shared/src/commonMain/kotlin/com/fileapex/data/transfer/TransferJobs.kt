package com.fileapex.data.transfer

import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.domain.transfer.TransferBatchScheduler
import com.fileapex.domain.transfer.TransferJob
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.generateDeviceId

/** How one item of a paste or download ended. */
internal class JobOutcome(val label: String, val failure: Throwable? = null)

/** One file, reported as a transfer of its own while it runs. */
internal fun fileJob(
    label: String,
    sizeBytes: Long,
    relativePath: String,
    isReceive: Boolean = false,
    action: suspend (progress: (Long, Long) -> Unit) -> Unit
) = TransferJob(label, sizeBytes, isDirectory = false, relativePath = relativePath) {
    val streamKey = "file|${generateDeviceId()}"
    TransferActivityGuard.beginTransfer(fileName = label, streamKey = streamKey, isReceive = isReceive)
    try {
        action { done, total ->
            TransferActivityGuard.updateProgress(done, if (total > 0L) total else sizeBytes, streamKey = streamKey)
        }
    } finally {
        TransferActivityGuard.endTransfer(streamKey = streamKey)
    }
    JobOutcome(label)
}

internal fun directoryJob(entry: MultiCopySource, action: suspend () -> Unit) =
    TransferJob(entry.fileName, 0L, isDirectory = true, relativePath = entry.relativeDestPath) {
        action()
        entry.listingError?.let { throw it }
        JobOutcome(entry.fileName)
    }

internal suspend fun runOrThrow(jobs: List<TransferJob<JobOutcome>>, failureKey: String) {
    val outcomes = TransferBatchScheduler.runAll(jobs) { job, failure -> JobOutcome(job.label, failure) }
    val failed = outcomes.filter { it.failure != null }
    if (failed.isEmpty()) return
    val first = failed.first()
    val firstError = checkNotNull(first.failure)
    if (outcomes.size == 1) throw firstError
    error(
        "${AppI18n.t(failureKey)} (${failed.size}/${outcomes.size}): ${first.label}: " +
            (firstError.message ?: firstError::class.simpleName.orEmpty())
    )
}
