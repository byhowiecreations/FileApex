package com.fileapex.network.routes

import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.io.*
import com.fileapex.network.ByteSpan
import com.fileapex.network.FileApexServer
import com.fileapex.network.RangeLedger
import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.TransferResumeProtocol
import com.fileapex.network.isPathAllowed
import com.fileapex.network.targetPathParam
import com.fileapex.platform.UniqueFileNames
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Each new transfer into a folder also clears what older ones left behind there. */
internal fun FileApexServer.sweepAbandonedParts(partPath: String) {
    File(partPath).parent?.let { abandonedParts.sweep(it, com.fileapex.util.TimeUtils.now()) }
}

internal class SegmentTarget(
    val resolvedPath: String,
    val partPath: String,
    val totalSize: Long,
    val txId: String,
    val senderId: String,
    val fileName: String
)

private val finalizeLocks = ConcurrentHashMap<String, Mutex>()

/** Finishing one file never waits for finishing another; only the same file is serialised. */
internal fun finalizeLockFor(partPath: String): Mutex = finalizeLocks.getOrPut(partPath) { Mutex() }

/** Parts with an upload-segment request still writing; prepare must not delete them. */
internal object ActiveSegmentWriters {
    private val counts = HashMap<String, Int>()
    private val countsLock = Lock()

    fun enter(partPath: String) = countsLock.withLock {
        counts[partPath] = (counts[partPath] ?: 0) + 1
    }

    fun exit(partPath: String) = countsLock.withLock {
        val next = (counts[partPath] ?: 1) - 1
        if (next <= 0) counts.remove(partPath) else counts[partPath] = next
    }

    fun isActive(partPath: String): Boolean = countsLock.withLock { counts.containsKey(partPath) }
}

internal suspend fun resolveSegmentTarget(server: FileApexServer, call: ApplicationCall): SegmentTarget? {
    val preferred = server.targetPathParam(call)?.takeIf { it.isNotBlank() }
    val totalSize = call.request.queryParameters[TransferResumeProtocol.TOTAL_SIZE_QUERY]?.toLongOrNull()
    if (preferred == null || totalSize == null || totalSize <= 0L) {
        call.respond(HttpStatusCode.BadRequest, "segment_target_invalid")
        return null
    }
    if (!server.isPathAllowed(preferred)) {
        call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
        return null
    }
    val resolved = UniqueFileNames.resolve(preferred)
    if (!server.isPathAllowed(resolved)) {
        call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
        return null
    }
    if (server.denyWrite(call, resolved)) return null
    val senderId = call.request.queryParameters["from"]
        ?: call.request.queryParameters[TransferResumeProtocol.SENDER_DEVICE_ID_QUERY]
        ?: ""
    val segmentTxId = call.request.queryParameters[TransferResumeProtocol.TRANSACTION_ID_QUERY].orEmpty()
    return SegmentTarget(
        resolvedPath = resolved,
        partPath = SocketFileStreamer.segmentPartPathFor(resolved, segmentTxId),
        totalSize = totalSize,
        txId = call.request.queryParameters[TransferResumeProtocol.TRANSACTION_ID_QUERY].orEmpty(),
        senderId = senderId,
        fileName = resolved.substringAfterLast('/').substringAfterLast('\\')
    )
}

/** The ranges already on disk. A sender that is about to start ([prepare]) gets a bad part dropped first, unless a request is still writing it. */
internal fun FileApexServer.segmentRanges(target: SegmentTarget, prepare: Boolean): List<ByteSpan> {
    if (!prepare) return RangeLedger.read(target.partPath, target.totalSize)
    sweepAbandonedParts(target.partPath)
    if (ActiveSegmentWriters.isActive(target.partPath)) return RangeLedger.read(target.partPath, target.totalSize)
    return RangeLedger.prepare(target.partPath, target.totalSize)
}
