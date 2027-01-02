package com.fileapex.network

import com.fileapex.io.*
import kotlinx.io.IOException
import com.fileapex.i18n.AppI18n
import com.fileapex.network.FileApexClient.Companion.PEER_CONNECT_TIMEOUT_MS
import com.fileapex.network.FileApexClient.Companion.TRANSFER_IDLE_TIMEOUT_MS
import com.fileapex.concurrent.AtomicLong
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withPermit
import kotlinx.io.Buffer
import kotlinx.io.files.Path
import kotlinx.io.readByteArray
import kotlinx.io.write
import com.fileapex.util.cancellableCatching

/**
 * Pulls files from paired peers: single resumable streams and parallel ranges. Request plumbing stays in [FileApexClient].
 */
class PeerDownloadClient internal constructor(private val http: FileApexClient, private val capabilities: TransferCapabilityCache) {
    private companion object {
        const val SHA256_HEX_LENGTH = 64
    }

    suspend fun downloadBytes(
        host: String,
        port: Int,
        remotePath: String,
        maxBytes: Long = 25L * 1024L * 1024L
    ): ByteArray {
        val sink = Buffer()
        var total = 0L
        streamRemoteFile(host, port, remotePath) { buffer, length ->
            total += length.toLong()
            if (total > maxBytes) {
                error(AppI18n.t("file_too_large_preview_mb", (maxBytes / (1024 * 1024)).toString()))
            }
            sink.write(buffer, startIndex = 0, endIndex = length)
        }
        return sink.readByteArray()
    }

    /**
     * Pulls a remote file to [localTargetPath]. Files at or above
     * [TransferRuntime.LARGE_FILE_THRESHOLD_BYTES] are fetched as parallel byte ranges when the
     * peer supports bounded streams; everything else uses one resumable stream.
     */
    suspend fun downloadToLocal(
        host: String,
        port: Int,
        remotePath: String,
        localTargetPath: String,
        expectedSizeBytes: Long? = null,
        /** The date the listing gave for the file; the copy gets it. 0 leaves the time of arrival. */
        modifiedEpochMs: Long = 0L,
        onProgress: ((receivedBytes: Long, totalBytes: Long) -> Unit)? = null
    ) {
        val targetPath = com.fileapex.platform.storableLocalPath(localTargetPath)
        val expected = expectedSizeBytes?.takeIf { it > 0L } ?: 0L
        val segments = TransferRuntime.segmentsFor(expected)
        if (segments > 1 && capabilities.of(host, port).rangedStream) {
            downloadSegmented(host, port, remotePath, targetPath, expected, segments, modifiedEpochMs, onProgress)
            return
        }
        val partPath = SocketFileStreamer.partPathFor(targetPath)
        var lastError: Throwable? = null
        for (attempt in 0 until TransferResumeProtocol.MAX_ATTEMPTS) {
            if (attempt > 0) {
                delay(TransferResumeProtocol.RETRY_DELAY_MS * attempt)
            }
            val requestedOffset = SocketFileStreamer.fileLength(partPath)
            if (expected > 0L && requestedOffset >= expected) {
                val failure = transferCatching {
                    verifyPart(host, port, remotePath, partPath)
                    SocketFileStreamer.finalizePart(partPath, targetPath, modifiedEpochMs = modifiedEpochMs)
                }.exceptionOrNull() ?: return
                if (failure is PeerUnreachableException || failure is TransferCancelledException ||
                    failure is RemoteFileUnavailableException
                ) {
                    throw failure
                }
                lastError = failure
                continue
            }
            val failure = transferCatching {
                TransferRuntime.streamBudget(host).withPermit {
                    downloadSingleStreamAttempt(
                        host, port, remotePath, targetPath, partPath, requestedOffset, expected, modifiedEpochMs, onProgress
                    )
                }
            }.exceptionOrNull() ?: return
            if (failure is PeerUnreachableException || failure is TransferCancelledException ||
                failure is RemoteFileUnavailableException
            ) {
                throw failure
            }
            lastError = failure
        }
        throw lastError ?: error(AppI18n.t("download_failed"))
    }

    private suspend fun downloadSingleStreamAttempt(
        host: String,
        port: Int,
        remotePath: String,
        localTargetPath: String,
        partPath: String,
        requestedOffset: Long,
        expectedSizeBytes: Long,
        modifiedEpochMs: Long,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        var appender: RandomAccessFile? = null
        try {
            var bytesWritten = requestedOffset
            streamRemoteFile(
                host = host,
                port = port,
                remotePath = remotePath,
                offset = requestedOffset,
                onStatus = { status ->
                    if (status in 200..299) {
                        val writeOffset = if (status == 206) requestedOffset else 0L
                        appender = SocketFileStreamer.openAppender(partPath, writeOffset)
                        bytesWritten = writeOffset
                    }
                }
            ) { buffer, length ->
                val raf = appender ?: error("Download body arrived before HTTP status")
                raf.write(buffer, 0, length)
                bytesWritten += length.toLong()
                if (expectedSizeBytes > 0L) onProgress?.invoke(bytesWritten, expectedSizeBytes)
            }
            if (expectedSizeBytes > 0L && bytesWritten != expectedSizeBytes) {
                error(
                    "Download incomplete for ${Path(localTargetPath).name} " +
                        "(got $bytesWritten bytes, expected $expectedSizeBytes)"
                )
            }
            try {
                appender?.close()
            } catch (_: IOException) {
            }
            appender = null
            verifyPart(host, port, remotePath, partPath)
            SocketFileStreamer.finalizePart(partPath, localTargetPath, modifiedEpochMs = modifiedEpochMs)
        } finally {
            try {
                appender?.close()
            } catch (_: IOException) {
            }
        }
    }

    private suspend fun downloadSegmented(
        host: String,
        port: Int,
        remotePath: String,
        localTargetPath: String,
        totalSize: Long,
        segments: Int,
        modifiedEpochMs: Long,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        val partPath = SocketFileStreamer.segmentPartPathFor(localTargetPath)
        File(partPath).parentFile?.mkdirs()
        val initial = RangeLedger.prepare(partPath, totalSize)
        val plan = TransferRanges.plan(totalSize, segments)
        val received = AtomicLong(TransferRanges.coveredBytes(initial).coerceAtMost(totalSize))
        onProgress?.invoke(received.get(), totalSize)
        coroutineScope {
            plan.map { segment ->
                async(TransferRuntime.outbound) {
                    downloadOneSegment(
                        host = host,
                        port = port,
                        remotePath = remotePath,
                        partPath = partPath,
                        totalSize = totalSize,
                        segment = segment,
                        isLast = segment.endExclusive == totalSize,
                        initial = initial
                    ) { delta ->
                        onProgress?.invoke(received.addAndGet(delta).coerceIn(0L, totalSize), totalSize)
                    }
                }
            }.awaitAll()
        }
        val ranges = RangeLedger.read(partPath, totalSize)
        check(TransferRanges.covers(ranges, totalSize) && SocketFileStreamer.fileLength(partPath) == totalSize) {
            "Download incomplete for ${Path(localTargetPath).name} " +
                "(got ${TransferRanges.coveredBytes(ranges)} bytes, expected $totalSize)"
        }
        verifyPart(host, port, remotePath, partPath)
        SocketFileStreamer.finalizePart(partPath, localTargetPath, modifiedEpochMs = modifiedEpochMs)
        RangeLedger.delete(partPath)
    }

    /**
     * The SHA-256 the source holds for [remotePath], or null when the peer is too old to serve one. A relay
     * hands it to the receiver, which refuses a file whose bytes do not match.
     */
    suspend fun remoteDigest(host: String, port: Int, remotePath: String): String? {
        if (!capabilities.of(host, port).digest) return null
        val response = http.boundGet(
            host, port,
            http.queryPath("/api/v1/files/digest", host, port, mapOf("path" to remotePath)),
            FileApexClient.TRANSFER_IDLE_TIMEOUT_MS
        )
        if (response.statusCode == 404) throw RemoteFileUnavailableException("The source no longer has this file")
        check(response.statusCode in 200..299) { "${AppI18n.t("download_failed")} (${response.statusCode})" }
        return response.body.trim().takeIf { it.length == SHA256_HEX_LENGTH }
            ?: error("The source returned an unreadable checksum")
    }

    /** A part becomes the file only when it hashes to what the source holds; a part that does not is dropped so the retry starts clean. */
    private suspend fun verifyPart(host: String, port: Int, remotePath: String, partPath: String) {
        val expected = remoteDigest(host, port, remotePath) ?: return
        val actual = com.fileapex.platform.fileDigest(partPath, -1L)
        if (actual == null || !actual.equals(expected, ignoreCase = true)) {
            SocketFileStreamer.deleteQuietly(partPath)
            RangeLedger.delete(partPath)
            error("${AppI18n.t("download_failed")}: the received bytes do not match the source")
        }
    }

    private suspend fun downloadOneSegment(
        host: String,
        port: Int,
        remotePath: String,
        partPath: String,
        totalSize: Long,
        segment: ByteSpan,
        isLast: Boolean,
        initial: List<ByteSpan>,
        onBytes: (Long) -> Unit
    ) {
        var known = initial
        var lastError: Throwable? = null
        for (attempt in 0 until TransferResumeProtocol.MAX_ATTEMPTS) {
            if (attempt > 0) {
                delay(TransferResumeProtocol.RETRY_DELAY_MS * attempt)
                known = RangeLedger.read(partPath, totalSize)
            }
            val from = TransferRanges.resumePoint(segment, known)
            if (from >= segment.endExclusive) return
            val failure = transferCatching {
                TransferRuntime.streamBudget(host).withPermit {
                    streamRangeToPart(host, port, remotePath, partPath, totalSize, from, segment.endExclusive, isLast, onBytes)
                }
            }.exceptionOrNull() ?: return
            if (failure is PeerUnreachableException || failure is SourceSizeChangedException ||
                failure is TransferCancelledException || failure is RemoteFileUnavailableException
            ) {
                throw failure
            }
            lastError = failure
        }
        throw lastError ?: error(AppI18n.t("download_failed"))
    }

    private suspend fun streamRangeToPart(
        host: String,
        port: Int,
        remotePath: String,
        partPath: String,
        totalSize: Long,
        from: Long,
        end: Long,
        isLast: Boolean,
        onBytes: (Long) -> Unit
    ) {
        // The last range asks for one byte past the expected end so a file that grew since
        // listing fails loudly instead of finalizing truncated.
        val requestLength = (end - from) + if (isLast) 1L else 0L
        RandomAccessFile(partPath, "rw").use { raf ->
            raf.seek(from)
            var position = from
            var recorded = from
            try {
                streamRemoteFile(
                    host = host,
                    port = port,
                    remotePath = remotePath,
                    offset = from,
                    length = requestLength
                ) { buffer, length ->
                    if (position + length > end) {
                        throw SourceSizeChangedException("Remote file is larger than $totalSize bytes: $remotePath")
                    }
                    raf.write(buffer, 0, length)
                    position += length.toLong()
                    onBytes(length.toLong())
                    if (position - recorded >= TransferRuntime.CHECKPOINT_BYTES) {
                        raf.sync()
                        RangeLedger.record(partPath, totalSize, ByteSpan(from, position))
                        recorded = position
                    }
                }
            } finally {
                if (position > recorded) {
                    cancellableCatching("PeerDownloadClient: raf.sync") {
                        raf.sync()
                        RangeLedger.record(partPath, totalSize, ByteSpan(from, position))
                    }
                }
            }
            check(position == end) { "Range incomplete ($position of $end) for $remotePath" }
        }
    }

    suspend fun streamRemoteFile(
        host: String,
        port: Int,
        remotePath: String,
        offset: Long = 0L,
        length: Long? = null,
        onStatus: ((Int) -> Unit)? = null,
        onChunk: suspend (ByteArray, Int) -> Unit
    ) {
        PeerLanHttpPolicy.ensureRoute(host)
        val params = buildMap {
            put("path", remotePath)
            if (offset > 0L) {
                put(TransferResumeProtocol.OFFSET_QUERY, offset.toString())
            }
            if (length != null && length > 0L) {
                put(TransferResumeProtocol.LENGTH_QUERY, length.toString())
            }
        }
        val result = peerHttpGetStreaming(
            host = host,
            port = port,
            pathWithQuery = http.withSenderQuery(
                http.queryPath(
                    basePath = "/api/v1/files/stream",
                    host = host,
                    port = port,
                    params = params
                )
            ),
            connectTimeoutMs = PEER_CONNECT_TIMEOUT_MS,
            readIdleTimeoutMs = TRANSFER_IDLE_TIMEOUT_MS,
            onChunk = onChunk,
            onStatus = onStatus
        ) ?: throw PeerUnreachableException(PeerLanHttpPolicy.unreachableMessage(host, port))
        if (result.statusCode == 403) {
            error(com.fileapex.i18n.AppI18n.t("pin_required_open_device"))
        }
        if (result.statusCode == 404) {
            throw RemoteFileUnavailableException("Peer cannot open $remotePath (404)")
        }
        require(result.statusCode in 200..299) {
            "Stream failed (${result.statusCode})"
        }
    }

    suspend fun fetchRemoteThumbnailBytes(
        host: String,
        port: Int,
        remotePath: String,
        maxEdge: Int = com.fileapex.domain.preview.RemoteThumbnailPolicy.DEFAULT_EDGE
    ): ByteArray? {
        PeerLanHttpPolicy.ensureRoute(host)
        val clamped = com.fileapex.domain.preview.RemoteThumbnailPolicy.clampEdge(maxEdge)
        val sink = Buffer()
        var total = 0L
        var overflow = false
        val result = peerHttpGetStreaming(
            host = host,
            port = port,
            pathWithQuery = http.withSenderQuery(
                http.queryPath(
                    basePath = "/api/v1/files/thumbnail",
                    host = host,
                    port = port,
                    params = mapOf(
                        "path" to remotePath,
                        "edge" to clamped.toString()
                    )
                )
            ),
            connectTimeoutMs = PEER_CONNECT_TIMEOUT_MS,
            readIdleTimeoutMs = PEER_CONNECT_TIMEOUT_MS,
            onChunk = { buffer, length ->
                total += length.toLong()
                if (total > com.fileapex.domain.preview.RemoteThumbnailPolicy.MAX_THUMBNAIL_BYTES) {
                    overflow = true
                } else {
                    sink.write(buffer, 0, length)
                }
            }
        ) ?: return null
        if (overflow || result.statusCode !in 200..299) return null
        return sink.readByteArray().takeIf { it.isNotEmpty() }
    }
}
