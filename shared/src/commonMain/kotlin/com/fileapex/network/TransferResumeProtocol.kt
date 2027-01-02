package com.fileapex.network

import com.fileapex.io.*
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.platform.UniqueFileNames
import kotlinx.serialization.Serializable

/**
 * Byte-offset handshake for on-demand LAN socket transfers (v0.8.2a).
 * Receiver reports how many bytes it already has on disk; sender seeks and streams the rest.
 */
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import com.fileapex.util.cancellableCatching

@Serializable
data class ResumeOffsetResponse(
    val offset: Long,
    val complete: Boolean = false
)

@Serializable
data class TransferPeerStateResponse(
    val transactionId: String,
    val status: String
)

@Serializable
data class TransferTransactionRecord(
    val transactionId: String,
    val senderDeviceId: String,
    val targetPath: String,
    val finalPath: String,
    val byteSize: Long,
    val timestampEpochMs: Long,
    val completedAtEpochMs: Long,
    val installAttempted: Boolean = false,
    val installed: Boolean = false
)

object TransferTransactionJournal {
    private const val MAX_ENTRIES = 200
    private const val SESSION_TTL_MS = 15 * 60 * 1000L
    private val records = mutableListOf<TransferTransactionRecord>()
    private val lock = Lock()

    fun recordCompleted(
        transactionId: String,
        senderDeviceId: String,
        targetPath: String,
        finalPath: String,
        byteSize: Long,
        timestampEpochMs: Long
    ) {
        if (transactionId.isBlank()) return
        val now = com.fileapex.util.TimeUtils.now()
        val record = TransferTransactionRecord(
            transactionId = transactionId,
            senderDeviceId = senderDeviceId,
            targetPath = targetPath,
            finalPath = finalPath,
            byteSize = byteSize,
            timestampEpochMs = timestampEpochMs,
            completedAtEpochMs = now
        )
        lock.withLock {
            records.removeAll { now - it.completedAtEpochMs > SESSION_TTL_MS }
            if (records.size >= MAX_ENTRIES) {
                records.removeAt(0)
            }
            records.add(record)
        }
        com.fileapex.update.PendingUpdateStore.saveTransactionRecord(record)
    }

    fun findCompleted(
        transactionId: String,
        senderDeviceId: String,
        expectedSize: Long
    ): TransferTransactionRecord? {
        if (transactionId.isBlank()) return null
        val now = com.fileapex.util.TimeUtils.now()
        val inMemory = lock.withLock {
            records.removeAll { now - it.completedAtEpochMs > SESSION_TTL_MS }
            records.firstOrNull { record ->
                record.transactionId == transactionId &&
                    (senderDeviceId.isBlank() || record.senderDeviceId.isBlank() || record.senderDeviceId.equals(senderDeviceId, ignoreCase = true)) &&
                    (expectedSize <= 0L || record.byteSize == expectedSize) &&
                    cancellableCatching("TransferResumeProtocol: File") { File(record.finalPath).exists() || SystemFileSystem.exists(Path(record.finalPath)) }.getOrDefault(false)
            }
        }
        if (inMemory != null) return inMemory

        val persisted = com.fileapex.update.PendingUpdateStore.getTransactionRecord(transactionId)
        if (persisted != null &&
            (senderDeviceId.isBlank() || persisted.senderDeviceId.isBlank() || persisted.senderDeviceId.equals(senderDeviceId, ignoreCase = true)) &&
            (expectedSize <= 0L || persisted.byteSize == expectedSize) &&
            cancellableCatching("TransferResumeProtocol: File") { File(persisted.finalPath).exists() || SystemFileSystem.exists(Path(persisted.finalPath)) }.getOrDefault(false)
        ) {
            lock.withLock { records.add(persisted) }
            return persisted
        }
        return null
    }

    fun findRecordByFilePath(filePath: String): TransferTransactionRecord? {
        if (filePath.isBlank()) return null
        val inMem = lock.withLock {
            records.firstOrNull { it.finalPath == filePath || it.targetPath == filePath }
        }
        if (inMem != null) return inMem
        return com.fileapex.update.PendingUpdateStore.findTransactionByFilePath(filePath)
    }

    fun markInstallAttempted(transactionId: String) {
        if (transactionId.isBlank()) return
        lock.withLock {
            val index = records.indexOfFirst { it.transactionId == transactionId }
            if (index >= 0) {
                records[index] = records[index].copy(installAttempted = true)
            }
        }
        com.fileapex.update.PendingUpdateStore.markTransactionInstallAttempted(transactionId)
    }

    fun markInstalled(transactionId: String) {
        if (transactionId.isBlank()) return
        lock.withLock {
            val index = records.indexOfFirst { it.transactionId == transactionId }
            if (index >= 0) {
                records[index] = records[index].copy(installAttempted = true, installed = true)
            }
        }
        com.fileapex.update.PendingUpdateStore.markTransactionInstalled(transactionId)
    }

    fun isInstalled(transactionId: String): Boolean {
        if (transactionId.isBlank()) return false
        val inMem = lock.withLock {
            records.firstOrNull { it.transactionId == transactionId }?.installed
        }
        if (inMem == true) return true
        return com.fileapex.update.PendingUpdateStore.isTransactionInstalled(transactionId)
    }

    fun purgeTransaction(transactionId: String) {
        if (transactionId.isBlank()) return
        lock.withLock {
            records.removeAll { it.transactionId == transactionId }
        }
        com.fileapex.update.PendingUpdateStore.purgeTransaction(transactionId)
    }

    fun purgeInstalledForSender(senderDeviceId: String) {
        if (senderDeviceId.isBlank()) return
        val toPurge = lock.withLock {
            records.filter { it.senderDeviceId == senderDeviceId && it.installed }
                .map { it.transactionId }
        }
        toPurge.forEach { purgeTransaction(it) }
    }
}

object TransferResumeProtocol {
    const val OFFSET_QUERY = "offset"
    const val LENGTH_QUERY = "length"
    const val PREPARE_QUERY = "prepare"
    const val TOTAL_SIZE_QUERY = "totalSize"
    const val EXPECTED_SIZE_QUERY = "expectedSize"
    const val TRANSACTION_ID_QUERY = "txId"
    const val TIMESTAMP_QUERY = "txTimestamp"
    const val SENDER_DEVICE_ID_QUERY = "senderId"
    const val SHA256_QUERY = "sha256"

    /** When the file was last changed on the sending device, in epoch milliseconds. Older devices do not send or read it. */
    const val MODIFIED_QUERY = "mtime"

    const val MAX_ATTEMPTS = 4
    const val RETRY_DELAY_MS = 750L

    fun parseByteOffset(queryOffset: String?, rangeHeader: String?): Long {
        queryOffset?.toLongOrNull()?.takeIf { it >= 0L }?.let { return it }
        return parseRangeStart(rangeHeader)
    }

    fun parseRangeStart(rangeHeader: String?): Long {
        val header = rangeHeader?.trim().orEmpty()
        if (header.isEmpty() || !header.startsWith("bytes=", ignoreCase = true)) return 0L
        val spec = header.substringAfter('=').substringBefore(',').trim()
        if (spec.startsWith('-')) return 0L
        return spec.substringBefore('-').trim().toLongOrNull()?.takeIf { it >= 0L } ?: 0L
    }

    fun parseContentRangeStart(contentRange: String?): Long {
        val header = contentRange?.trim().orEmpty()
        if (header.isEmpty() || !header.startsWith("bytes", ignoreCase = true)) return 0L
        val spec = header.substringAfter(' ').trim()
        if (spec.startsWith('*')) return 0L
        return spec.substringBefore('-').trim().toLongOrNull()?.takeIf { it >= 0L } ?: 0L
    }

    fun parseTotalSize(queryTotal: String?, contentRange: String?, sessionLength: Long?, offset: Long): Long? {
        queryTotal?.toLongOrNull()?.takeIf { it >= 0L }?.let { return it }
        parseContentRangeTotal(contentRange)?.let { return it }
        if (sessionLength != null && sessionLength >= 0L) {
            return offset + sessionLength
        }
        return null
    }

    fun parseContentRangeTotal(contentRange: String?): Long? {
        val header = contentRange?.trim().orEmpty()
        if (header.isEmpty()) return null
        val total = header.substringAfterLast('/').trim()
        if (total.isEmpty() || total == "*") return null
        return total.toLongOrNull()?.takeIf { it >= 0L }
    }

    fun inspectIncoming(
        preferredPath: String,
        expectedSize: Long,
        transactionId: String = "",
        senderDeviceId: String = "",
        backup: Boolean = false,
        expectedSha256: String = "",
        store: (partPath: String, targetPath: String) -> Unit = { part, target -> SocketFileStreamer.finalizePart(part, target, overwrite = backup) }
    ): ResumeOffsetResponse {
        if (transactionId.isNotBlank()) {
            val completedRecord = TransferTransactionJournal.findCompleted(transactionId, senderDeviceId, expectedSize)
            if (completedRecord != null) {
                return ResumeOffsetResponse(offset = completedRecord.byteSize, complete = true)
            }
        }
        // A backup replaces the file at the preferred path, so its part sits beside that file.
        // Any other upload lands at the first free numbered name, and only that name's part counts.
        val resolved = if (backup) preferredPath else UniqueFileNames.resolve(preferredPath)
        val partPath = SocketFileStreamer.partPathFor(resolved, transactionId)
        val onDisk = SocketFileStreamer.fileLength(partPath)
        if (expectedSize > 0L && onDisk > expectedSize) {
            return ResumeOffsetResponse(offset = 0L, complete = false)
        }
        if (expectedSize > 0L && onDisk == expectedSize) {
            // A part of the right length is only a file once its bytes match the sender's hash.
            val actual = if (expectedSha256.isBlank()) null else com.fileapex.platform.fileDigest(partPath, -1L)
            if (actual == null || !actual.equals(expectedSha256, ignoreCase = true)) {
                SocketFileStreamer.deleteQuietly(partPath)
                return ResumeOffsetResponse(offset = 0L, complete = false)
            }
            store(partPath, resolved)
            return ResumeOffsetResponse(offset = onDisk, complete = true)
        }
        return ResumeOffsetResponse(offset = onDisk, complete = false)
    }
}
