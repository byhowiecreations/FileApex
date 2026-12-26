package com.fileapex.network

import com.fileapex.i18n.AppI18n
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit

/**
 * Streams a file from one peer straight into another without touching local disk: reads through [PeerDownloadClient],
 * writes through [PeerUploadClient], and carries the source's SHA-256 so the receiver can refuse a copy that differs.
 */
class PeerRelayClient internal constructor(
    private val capabilities: TransferCapabilityCache,
    private val downloads: PeerDownloadClient,
    private val uploads: PeerUploadClient
) {
    /**
     * Streams a file from one peer straight into another without touching local disk.
     * Large files go as parallel ranges when both peers support it.
     */
    suspend fun relayRemoteFile(
        sourceHost: String,
        sourcePort: Int,
        sourcePath: String,
        sizeBytes: Long,
        host: String,
        port: Int,
        remoteTargetPath: String,
        transactionId: String,
        transactionTimestampEpochMs: Long,
        modifiedEpochMs: Long = 0L,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null
    ) {
        val sha256 = downloads.remoteDigest(sourceHost, sourcePort, sourcePath).orEmpty()
        val segments = TransferRuntime.segmentsFor(sizeBytes)
        if (segments > 1 &&
            capabilities.of(host, port).segmentedUpload &&
            capabilities.of(sourceHost, sourcePort).rangedStream
        ) {
            uploads.uploadSegmented(
                host = host,
                port = port,
                remoteTargetPath = remoteTargetPath,
                totalSize = sizeBytes,
                segments = segments,
                transactionId = transactionId,
                transactionTimestamp = transactionTimestampEpochMs,
                sha256 = sha256,
                modifiedEpochMs = modifiedEpochMs,
                onProgress = onProgress
            ) { start, end, pathWithQuery, onSent ->
                relayRange(sourceHost, sourcePort, sourcePath, host, port, pathWithQuery, start, end, onSent)
            }
            return
        }
        relaySingleStream(
            sourceHost = sourceHost,
            sourcePort = sourcePort,
            sourcePath = sourcePath,
            sizeBytes = sizeBytes,
            host = host,
            port = port,
            remoteTargetPath = remoteTargetPath,
            transactionId = transactionId,
            transactionTimestampEpochMs = transactionTimestampEpochMs,
            sha256 = sha256,
            modifiedEpochMs = modifiedEpochMs,
            onProgress = onProgress
        )
    }

    private suspend fun relayRange(
        sourceHost: String,
        sourcePort: Int,
        sourcePath: String,
        host: String,
        port: Int,
        pathWithQuery: String,
        start: Long,
        end: Long,
        onSent: (Long) -> Unit
    ): PeerBoundHttpResponse? = coroutineScope {
        val length = end - start
        val chunks = Channel<ByteArray>(capacity = RELAY_CHANNEL_CAPACITY)
        val producer = launch(TransferRuntime.outbound) {
            var produced = 0L
            try {
                downloads.streamRemoteFile(sourceHost, sourcePort, sourcePath, offset = start, length = length) { buffer, read ->
                    if (produced + read > length) {
                        throw SourceSizeChangedException("Source sent more than the requested range: $sourcePath")
                    }
                    chunks.send(buffer.copyOf(read))
                    produced += read.toLong()
                    onSent(produced)
                }
                chunks.close()
            } catch (error: Throwable) {
                chunks.close(error)
                throw error
            }
        }
        val response = try {
            uploads.sendChunks(host, port, pathWithQuery, chunks, length)
        } catch (error: Throwable) {
            producer.cancel()
            throw error
        }
        if (response == null) {
            // Upload never connected, so nothing drains the channel; the producer would park forever.
            producer.cancel()
        } else {
            producer.join()
        }
        response
    }

    private suspend fun relaySingleStream(
        sourceHost: String,
        sourcePort: Int,
        sourcePath: String,
        sizeBytes: Long,
        host: String,
        port: Int,
        remoteTargetPath: String,
        transactionId: String,
        transactionTimestampEpochMs: Long,
        sha256: String,
        modifiedEpochMs: Long,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)?
    ) {
        var lastError: Throwable? = null
        for (attempt in 0 until TransferResumeProtocol.MAX_ATTEMPTS) {
            if (attempt > 0) {
                delay(TransferResumeProtocol.RETRY_DELAY_MS * attempt)
            }
            val offset = if (sizeBytes > 0L) {
                uploads.queryUploadResumeOffset(host, port, remoteTargetPath, sizeBytes, transactionId, sha256 = sha256, modifiedEpochMs = modifiedEpochMs).coerceAtMost(sizeBytes)
            } else {
                0L
            }
            if (sizeBytes > 0L && offset >= sizeBytes) {
                onProgress?.invoke(sizeBytes, sizeBytes)
                return
            }
            val failure = transferCatching {
                TransferRuntime.streamBudget(host).withPermit {
                    coroutineScope {
                        val chunks = Channel<ByteArray>(capacity = RELAY_CHANNEL_CAPACITY)
                        val producer = launch(TransferRuntime.outbound) {
                            var sent = offset
                            try {
                                downloads.streamRemoteFile(sourceHost, sourcePort, sourcePath, offset = offset) { buffer, read ->
                                    chunks.send(buffer.copyOf(read))
                                    sent += read.toLong()
                                    if (sizeBytes > 0L) onProgress?.invoke(sent, sizeBytes)
                                }
                                chunks.close()
                            } catch (error: Throwable) {
                                chunks.close(error)
                                throw error
                            }
                        }
                        try {
                            uploads.uploadFromChunkChannel(
                                host = host,
                                port = port,
                                remoteTargetPath = remoteTargetPath,
                                chunks = chunks,
                                contentLength = (sizeBytes - offset).takeIf { sizeBytes > 0L },
                                resumeOffset = offset,
                                totalSize = sizeBytes.takeIf { it > 0L },
                                transactionId = transactionId,
                                transactionTimestampEpochMs = transactionTimestampEpochMs,
                                sha256 = sha256,
                                modifiedEpochMs = modifiedEpochMs
                            )
                        } catch (error: Throwable) {
                            producer.cancel()
                            throw error
                        }
                        producer.join()
                    }
                }
            }.exceptionOrNull() ?: return
            if (failure is PeerUnreachableException || failure is TransferCancelledException) throw failure
            lastError = failure
        }
        throw lastError ?: error(AppI18n.t("upload_failed"))
    }

    private companion object {
        const val RELAY_CHANNEL_CAPACITY = 2
    }
}
