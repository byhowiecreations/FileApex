package com.fileapex.network.routes

import com.fileapex.io.*
import com.fileapex.network.ByteSpan
import com.fileapex.network.InFlightSegmentBytes
import com.fileapex.network.RangeLedger
import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.TransferRuntime
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val UPLOAD_IDLE_TIMEOUT_MS = 60_000L

/**
 * Reads an upload body without hanging when the sender closes early or stalls.
 * URLSession clients send Content-Length; FileApex/Ktor senders may use chunked EOF.
 * Partial files are kept at [targetPath] so a later request can resume from disk length.
 */
internal suspend fun receiveUploadBytes(
    channel: ByteReadChannel,
    targetPath: String,
    startOffset: Long,
    expectedLength: Long?,
    onBytesReceived: (Long) -> Unit = {}
): Long = withContext(TransferRuntime.inbound) {
    var received = 0L
    var idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
    SocketFileStreamer.openAppender(targetPath, startOffset).use { raf ->
        val buffer = ByteArray(SocketFileStreamer.BUFFER_BYTES)
        while (expectedLength == null || received < expectedLength) {
            if (TimeUtils.now() >= idleDeadlineMs) break
            val remaining = expectedLength?.minus(received)
            val want = if (remaining == null) {
                buffer.size
            } else {
                minOf(buffer.size.toLong(), remaining).toInt().coerceAtLeast(1)
            }
            val read = channel.readAvailable(buffer, 0, want)
            when {
                read > 0 -> {
                    raf.write(buffer, 0, read)
                    received += read.toLong()
                    onBytesReceived(received)
                    idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
                }
                channel.isClosedForRead -> break
                expectedLength != null && received >= expectedLength -> break
                !awaitUploadContent(channel) -> break
            }
        }
    }
    received
}

/**
 * Writes one byte range of a segmented upload in place. Progress is flushed and recorded
 * in [RangeLedger] every [TransferRuntime.CHECKPOINT_BYTES] and when the request ends, so
 * a dropped connection only re-sends the unrecorded tail.
 */
internal suspend fun receiveSegmentBytes(
    channel: ByteReadChannel,
    partPath: String,
    totalSize: Long,
    offset: Long,
    length: Long,
    onBytesReceived: (Long) -> Unit = {}
): Long = withContext(TransferRuntime.inbound) {
    var received = 0L
    var recorded = 0L
    var idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
    val file = File(partPath)
    file.parentFile?.mkdirs()
    RandomAccessFile(file, "rw").use { raf ->
        raf.seek(offset)
        val buffer = ByteArray(SocketFileStreamer.BUFFER_BYTES)
        try {
            while (received < length) {
                if (TimeUtils.now() >= idleDeadlineMs) break
                val want = minOf(buffer.size.toLong(), length - received).toInt()
                val read = channel.readAvailable(buffer, 0, want)
                when {
                    read > 0 -> {
                        raf.write(buffer, 0, read)
                        received += read.toLong()
                        onBytesReceived(received)
                        idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
                        if (received - recorded >= TransferRuntime.CHECKPOINT_BYTES) {
                            raf.sync()
                            RangeLedger.record(partPath, totalSize, ByteSpan(offset, offset + received))
                            recorded = received
                        }
                        InFlightSegmentBytes.update(partPath, offset, received - recorded)
                    }
                    channel.isClosedForRead -> break
                    !awaitUploadContent(channel) -> break
                }
            }
        } finally {
            if (received > recorded) {
                cancellableCatching("InboundBodies: raf.sync") {
                    raf.sync()
                    RangeLedger.record(partPath, totalSize, ByteSpan(offset, offset + received))
                }
            }
            InFlightSegmentBytes.clear(partPath, offset)
        }
    }
    received
}

// A sender that stalls without closing must not pin a handler forever.
private suspend fun awaitUploadContent(channel: ByteReadChannel): Boolean =
    withTimeoutOrNull(UPLOAD_IDLE_TIMEOUT_MS) { channel.awaitContent() } ?: false
