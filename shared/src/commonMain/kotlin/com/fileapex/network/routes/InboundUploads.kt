package com.fileapex.network.routes

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.io.*
import com.fileapex.network.FileApexServer
import com.fileapex.network.InFlightSegmentBytes
import com.fileapex.network.RangeLedger
import com.fileapex.network.ReceiverCancelRegistry
import com.fileapex.network.ResumeOffsetResponse
import com.fileapex.network.SegmentStateResponse
import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.TransferRanges
import com.fileapex.network.TransferResumeProtocol
import com.fileapex.network.TransferRuntime
import com.fileapex.network.TransferTransactionJournal
import com.fileapex.platform.fileDigest
import com.fileapex.platform.notifyFilesReceived
import com.fileapex.update.BulletinApkUpdateCoordinator
import com.fileapex.update.BulletinApkUpdatePolicy
import com.fileapex.util.TimeUtils
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One file a peer is sending, with its path already checked. [totalSize] is null when the sender did not say. */
internal data class InboundFile(
    val targetPath: String,
    val totalSize: Long?,
    val txId: String,
    val senderId: String,
    val sha256: String,
    val sentAtEpochMs: Long,
    /** A folder backup replaces the earlier copy and, arriving in bulk, is not announced per file. */
    val backup: Boolean = false,
    /** When the sender's file was last changed; 0 when it did not say. */
    val modifiedEpochMs: Long = 0L
) {
    val fileName: String get() = logName(targetPath)
    /** One part per transaction: a retry resumes its own bytes, another upload of the same name never writes into it. */
    val partPath: String get() = SocketFileStreamer.partPathFor(targetPath, txId)
    val segmentPartPath: String get() = SocketFileStreamer.segmentPartPathFor(targetPath, txId)
}

internal enum class UploadRefusal(val code: String) {
    OffsetInvalid("resume_offset_invalid"),
    Empty("upload_empty"),
    Incomplete("upload_incomplete"),
    ChecksumMismatch("checksum_mismatch"),
    SegmentRangeInvalid("segment_range_invalid"),
    SegmentIncomplete("segment_incomplete"),
    SegmentsMissing("segments_missing"),
    Superseded("upload_superseded")
}

internal sealed interface UploadResult {
    class Stored(val file: InboundFile, val finalPath: String) : UploadResult
    data object AlreadyStored : UploadResult
    data object SegmentWritten : UploadResult
    data object Cancelled : UploadResult
    class Refused(val reason: UploadRefusal) : UploadResult
}

/** Everything between an accepted upload request and the finished file; the routes only read the request and answer it. */
internal class InboundUploads(private val server: FileApexServer) {
    fun isStored(file: InboundFile): Boolean =
        file.txId.isNotBlank() && TransferTransactionJournal.findCompleted(file.txId, file.senderId, file.totalSize ?: 0L) != null

    /** Where the sender should go on. A part that has every byte is stored here, so the sender need not send it again. */
    suspend fun resumeState(preferredPath: String, file: InboundFile): ResumeOffsetResponse {
        val expected = file.totalSize ?: 0L
        val key = turnKey(file, file.partPath)
        if (file.txId.isBlank() && turns.isTaken(key)) {
            val arrived = SocketFileStreamer.fileLength(file.partPath)
            return ResumeOffsetResponse(offset = arrived.takeIf { it < expected } ?: 0L, complete = false)
        }
        var stored: UploadResult.Stored? = null
        val state = turns.take(key, takeOver = file.txId.isNotBlank()) {
            withContext(TransferRuntime.inbound) {
                TransferResumeProtocol.inspectIncoming(preferredPath, expected, file.txId, file.senderId, file.backup, file.sha256) { part, target ->
                    stored = store(file.copy(targetPath = target), part, expected)
                }
            }
        }
        stored?.let(::announce)
        return state
    }

    suspend fun receiveWhole(file: InboundFile, channel: ByteReadChannel, offset: Long, sessionLength: Long?): UploadResult {
        val part = file.partPath
        val cancelKey = file.txId.ifBlank { part }
        withContext(TransferRuntime.inbound) { sweepAbandonedParts(part) }
        return turns.take(turnKey(file, part), takeOver = file.txId.isNotBlank()) { turn ->
            if (isStored(file)) return@take UploadResult.AlreadyStored
            if (ReceiverCancelRegistry.isCancelled(cancelKey)) return@take UploadResult.Cancelled
            val existing = SocketFileStreamer.fileLength(part)
            if (offset > existing) {
                server.onLog("upload resume gap file=${logName(part)} offset=$offset existing=$existing", null)
                return@take UploadResult.Refused(UploadRefusal.OffsetInvalid)
            }
            var cancelled = false
            val received = turn.receive {
                trackInboundUpload(file.fileName, file.senderId, cancelKey, offset, file.totalSize ?: 0L) { onBytes ->
                    receiveCancelable(cancelKey, part) { receiveUploadBytes(channel, part, offset, sessionLength, onBytes) }
                } ?: 0L.also { cancelled = true }
            } ?: return@take UploadResult.Refused(UploadRefusal.Superseded)
            if (cancelled) return@take UploadResult.Cancelled
            val total = offset + received
            val complete = total > 0L && (file.totalSize == null || total == file.totalSize)
            if (!complete) {
                val reason = if (total <= 0L) UploadRefusal.Empty else UploadRefusal.Incomplete
                server.onLog("upload paused file=${logName(part)} offset=$offset session=$received total=${file.totalSize} reason=${reason.code}", null)
                if (total <= 0L) SocketFileStreamer.deleteQuietly(part)
                return@take UploadResult.Refused(reason)
            }
            withContext(TransferRuntime.inbound) { checkAndStore(file, part, total) }
        }
    }

    /** Null when the receiving user cancelled the transfer. */
    suspend fun segmentState(file: InboundFile, prepare: Boolean): SegmentStateResponse? {
        val part = file.segmentPartPath
        if (ReceiverCancelRegistry.isCancelled(file.txId.ifBlank { part })) return null
        if (isStored(file)) return SegmentStateResponse(complete = true)
        val total = file.totalSize ?: 0L
        val ranges = withContext(TransferRuntime.inbound) {
            if (prepare) sweepAbandonedParts(part)
            // A sender that is about to start gets a bad part dropped first, unless a request is still writing it.
            if (prepare && !segmentWriters.isActive(part)) RangeLedger.prepare(part, total) else RangeLedger.read(part, total)
        }
        return SegmentStateResponse(complete = false, ranges = ranges, inFlightBytes = InFlightSegmentBytes.sum(part))
    }

    suspend fun receiveSegment(file: InboundFile, channel: ByteReadChannel, offset: Long, length: Long): UploadResult {
        val part = file.segmentPartPath
        val total = file.totalSize ?: 0L
        val cancelKey = file.txId.ifBlank { part }
        if (ReceiverCancelRegistry.isCancelled(cancelKey)) return UploadResult.Cancelled
        if (offset < 0L || length <= 0L || length > total - offset) return UploadResult.Refused(UploadRefusal.SegmentRangeInvalid)
        segmentWriters.enter(part)
        val received = try {
            InboundSegmentProgress.trackSegment(part, file.fileName, file.senderId, total) { onBytes ->
                receiveCancelable(cancelKey, part) { receiveSegmentBytes(channel, part, total, offset, length, onBytes) }
            }
        } finally {
            segmentWriters.exit(part)
        } ?: return UploadResult.Cancelled
        if (received == length) return UploadResult.SegmentWritten
        server.onLog("segment paused file=${logName(part)} offset=$offset got=$received want=$length", null)
        return UploadResult.Refused(UploadRefusal.SegmentIncomplete)
    }

    suspend fun completeSegments(file: InboundFile): UploadResult {
        val part = file.segmentPartPath
        val total = file.totalSize ?: 0L
        return turns.take(turnKey(file, part), takeOver = false) {
            if (isStored(file)) return@take UploadResult.AlreadyStored
            withContext(TransferRuntime.inbound) {
                if (!TransferRanges.covers(RangeLedger.read(part, total), total) || SocketFileStreamer.fileLength(part) != total) {
                    UploadResult.Refused(UploadRefusal.SegmentsMissing)
                } else {
                    checkAndStore(file, part, total).also { RangeLedger.delete(part) }
                }
            }
        }
    }

    /** Tells the user, or installs an app update a paired device sent. Called after the answer, since an install ends this process. */
    fun announce(stored: UploadResult.Stored) {
        val file = stored.file
        val name = logName(stored.finalPath)
        if (file.backup || name.isBlank()) return
        val onDisk = File(stored.finalPath)
        if (!BulletinApkUpdatePolicy.shouldAutoUpdateDirectFile(name, onDisk.length(), onDisk.lastModified(), transactionId = file.txId)) {
            notifyFilesReceived(listOf(name), listOf(stored.finalPath))
            return
        }
        server.serverScope.launch {
            delay(200)
            BulletinApkUpdateCoordinator.triggerDirectApkInstall(
                localPath = stored.finalPath,
                version = BulletinApkUpdatePolicy.extractVersionFromApkName(name) ?: "v0.0.0",
                fileName = name,
                transactionId = file.txId,
                transactionTimestampEpochMs = file.sentAtEpochMs,
                senderDeviceId = file.senderId
            )
        }
    }

    private fun checkAndStore(file: InboundFile, part: String, byteSize: Long): UploadResult {
        val actual = fileDigest(part, -1L)
        if (actual == null || !actual.equals(file.sha256, ignoreCase = true)) {
            server.onLog("upload checksum mismatch expected=${file.sha256} got=$actual", null)
            // A part that fails its hash is useless to resume: drop it so the retry starts clean.
            SocketFileStreamer.deleteQuietly(part)
            return UploadResult.Refused(UploadRefusal.ChecksumMismatch)
        }
        return store(file, part, byteSize)
    }

    private fun store(file: InboundFile, part: String, byteSize: Long): UploadResult.Stored {
        val finalPath = SocketFileStreamer.finalizePart(part, file.targetPath, overwrite = file.backup, modifiedEpochMs = file.modifiedEpochMs)
        File(finalPath).parent?.let(server.localFiles::invalidateCache)
        if (file.txId.isNotBlank()) {
            TransferTransactionJournal.recordCompleted(
                transactionId = file.txId,
                senderDeviceId = file.senderId,
                targetPath = file.targetPath,
                finalPath = finalPath,
                byteSize = byteSize,
                timestampEpochMs = file.sentAtEpochMs
            )
        }
        server.onLog("TransferLog: [txId=${file.txId}] sender=${file.senderId} file=${logName(finalPath)} bytes=$byteSize timestamp=${file.sentAtEpochMs}", null)
        return UploadResult.Stored(file, finalPath)
    }

    /** Each new transfer into a folder also clears what older ones left behind there. */
    private fun sweepAbandonedParts(partPath: String) {
        File(partPath).parent?.let { server.abandonedParts.sweep(it, TimeUtils.now()) }
    }

    /** By transaction, not by part: once the file is stored, a repeated request resolves to the next free name. */
    private fun turnKey(file: InboundFile, part: String) = if (file.txId.isBlank()) part else "${file.senderId}|${file.txId}"

    private companion object {
        // Shared by every server of this process: a restarted one can meet requests of the one before it.
        val turns = UploadTurns()
        val segmentWriters = ActiveSegmentWriters()
    }
}

/** Parts with a segment request still writing; preparing a transfer must not delete them. */
private class ActiveSegmentWriters {
    private val counts = HashMap<String, Int>()
    private val lock = Lock()

    fun enter(partPath: String) = lock.withLock { counts[partPath] = (counts[partPath] ?: 0) + 1 }

    fun exit(partPath: String) = lock.withLock {
        val next = (counts[partPath] ?: 1) - 1
        if (next <= 0) counts.remove(partPath) else counts[partPath] = next
    }

    fun isActive(partPath: String): Boolean = lock.withLock { partPath in counts }
}
