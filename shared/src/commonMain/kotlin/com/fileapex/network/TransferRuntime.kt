package com.fileapex.network

import com.fileapex.concurrent.boundedDispatcher
import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.platform.isTransferLowPowerMode
import com.fileapex.util.cancellableCatching
import com.fileapex.concurrent.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Semaphore

/**
 * Thread pools, stream limits, and size thresholds for LAN file transfers.
 *
 * Only leaf byte streams (one socket moving file bytes) take a [streamBudget] permit of their device, and a
 * holder never asks for a second one. Fan-out writers fed by a shared producer must not take
 * permits: a writer parked on the semaphore would stall the producer and every sibling.
 */
object TransferRuntime {
    const val LARGE_FILE_THRESHOLD_BYTES = 64L * 1024L * 1024L
    const val TOTAL_STREAM_BUDGET = 8
    const val CHECKPOINT_BYTES = 16L * 1024L * 1024L

    private const val SEGMENTS_PER_LARGE_FILE = 4
    private const val LOW_POWER_SEGMENTS = 2
    private const val SMALL_FILE_WORKERS = 4
    private const val LOW_POWER_SMALL_FILE_WORKERS = 2
    private const val IDLE_THREAD_KEEPALIVE_SECONDS = 30L

    private val budgets = ConcurrentHashMap<String, Semaphore>()

    /** Each device has its own budget: streams to one device never wait for streams to another. */
    fun streamBudget(host: String): Semaphore = budgets.getOrPut(host.trim().lowercase()) { Semaphore(TOTAL_STREAM_BUDGET) }

    // Sized above the stream budget: relay segments hold a reader and a writer thread each,
    // and fan-out writers sit outside the budget.
    val outbound: CoroutineDispatcher = boundedDispatcher("fileapex-transfer-out", 64, IDLE_THREAD_KEEPALIVE_SECONDS)

    val inbound: CoroutineDispatcher = boundedDispatcher("fileapex-transfer-in", 48, IDLE_THREAD_KEEPALIVE_SECONDS)

    fun segmentsFor(sizeBytes: Long): Int = when {
        sizeBytes < LARGE_FILE_THRESHOLD_BYTES -> 1
        isTransferLowPowerMode() -> LOW_POWER_SEGMENTS
        else -> SEGMENTS_PER_LARGE_FILE
    }

    fun smallFileWorkers(): Int =
        if (isTransferLowPowerMode()) LOW_POWER_SMALL_FILE_WORKERS else SMALL_FILE_WORKERS

    fun isLargeFile(sizeBytes: Long): Boolean = sizeBytes >= LARGE_FILE_THRESHOLD_BYTES
}

internal inline fun <T> transferCatching(what: String? = null, block: () -> T): Result<T> = cancellableCatching(what, block)

/** No bind candidate could open a TCP connection to the peer endpoint. */
class PeerUnreachableException(message: String) : IllegalStateException(message)

/** The peer answered 404 for a file we listed: it is gone, or the peer's app may not be allowed to open it (Android without All Files Access). */
class RemoteFileUnavailableException(message: String) : IllegalStateException(message)

/** What a device answers, with 403, for a folder it does not share. Older versions and the Docker node send the same text. */
internal const val PATH_OUTSIDE_SHARED_ROOT = "Path outside shared root"

/** The other device answered, but could not list the folder. The text holds neither its address nor the path. */
class RemoteFolderUnavailableException(val statusCode: Int) : IllegalStateException("List failed ($statusCode)")

/** The user stopped the batch; the queue keeps the item for a manual retry instead of re-sending it. */
class TransferCancelledException : IllegalStateException(com.fileapex.i18n.AppI18n.t("transfer_cancelled"))

/** Source no longer matches the size the transfer was planned for; retrying cannot help. */
internal class SourceSizeChangedException(message: String) : IllegalStateException(message)
