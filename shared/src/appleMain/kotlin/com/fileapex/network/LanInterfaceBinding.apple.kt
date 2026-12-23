@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FATlsConnection
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.domain.transfer.TransferOwner
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.domain.presence.PeerRefusals
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.util.NetworkUtils
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.IOException

private const val CONTROL_MIN_READ_MS = 250L
private const val CONTROL_MAX_READ_MS = 60_000L
private const val IDLE_MIN_MS = 1_000L
private const val IDLE_MAX_MS = 600_000L

/** Runs [block] while a cancelled coroutine closes [stream], which is what ends a blocking read on a slow peer. */
private suspend fun <T> PeerStream.guarded(block: suspend () -> T): T = coroutineScope {
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            close()
        }
    }
    try {
        block()
    } finally {
        watcher.cancel()
        close()
    }
}

private suspend fun cancelledOrNull(): CancellationException? =
    if (currentCoroutineContext().isActive) null else CancellationException("peer request cancelled")

private suspend fun controlRequest(
    method: String,
    host: String,
    port: Int,
    path: String,
    body: String?,
    contentType: String?,
    timeoutMs: Long
): PeerBoundHttpResponse {
    val readMs = timeoutMs.coerceIn(CONTROL_MIN_READ_MS, CONTROL_MAX_READ_MS).toInt()
    val stream = openPeerStream(host, port, timeoutMs.coerceIn(250L, 10_000L).toInt(), readMs)
    try {
        val payload = body?.encodeToByteArray()
        stream.write(HttpRequestWriter.head(method, host, port, path, "application/json", contentType.takeIf { payload != null }, payload?.size?.toLong(), chunked = false))
        if (payload != null) stream.write(payload)
        val reader = HttpResponseReader(stream)
        val head = reader.readHead()
        val bytes = ByteArrayCollector()
        reader.readBody(head, MAX_PEER_RESPONSE_BYTES.toLong()) { data, offset, length -> bytes.add(data, offset, length) }
        return PeerBoundHttpResponse(head.status, bytes.toByteArray().decodeToString().trim(), head.headers)
    } finally {
        stream.close()
    }
}

private class ByteArrayCollector {
    private var data = ByteArray(1024)
    private var size = 0

    fun add(source: ByteArray, offset: Int, length: Int) {
        if (size + length > data.size) data = data.copyOf(maxOf(data.size * 2, size + length))
        source.copyInto(data, size, offset, offset + length)
        size += length
    }

    fun toByteArray(): ByteArray = data.copyOf(size)
}

private suspend fun small(method: String, host: String, port: Int, path: String, body: String?, contentType: String?, timeoutMs: Long): PeerBoundHttpResponse? =
    withContext(Dispatchers.IO) {
        if (PlainHttpGuard.blocks(host, port, path)) return@withContext null
        try {
            val response = controlRequest(method, host, port, path, body, contentType, timeoutMs)
            if (response.statusCode > 0) PeerRefusals.onAnswer(host, port, response.statusCode, response.body)
            response
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            println("PeerBoundHttp: $method ${NetworkUtils.lastOctetLabel(host)}:$port failed - ${error::class.simpleName}: ${error.message}")
            if (UserFacingErrors.isPeerRefusal(error)) PeerRefusals.onRefusedHost(host, port)
            null
        }
    }

actual internal suspend fun peerChainGetUnpinned(host: String, tlsPort: Int, timeoutMs: Long): PeerBoundHttpResponse? = withContext(Dispatchers.IO) {
    val connection = FATlsConnection(host, tlsPort, AppleTlsIdentityStore.getOrCreate()) { true }
    if (!connection.connectWithTimeoutMs(timeoutMs.coerceIn(250L, 10_000L).toInt())) {
        println("PeerBoundHttp: unpinned chain read ${NetworkUtils.lastOctetLabel(host)}:$tlsPort could not connect - ${connection.failure}")
        connection.close()
        return@withContext null
    }
    val stream = openTlsStream(connection, timeoutMs.coerceIn(CONTROL_MIN_READ_MS, CONTROL_MAX_READ_MS).toInt())
    try {
        stream.write("GET ${UNPINNED_CHAIN_PATH} HTTP/1.1\r\nHost: $host:$tlsPort\r\nConnection: close\r\n\r\n".encodeToByteArray())
        val reader = HttpResponseReader(stream)
        val head = reader.readHead()
        val bytes = ByteArrayCollector()
        reader.readBody(head, MAX_PEER_RESPONSE_BYTES.toLong()) { data, offset, length -> bytes.add(data, offset, length) }
        PeerBoundHttpResponse(head.status, bytes.toByteArray().decodeToString().trim())
    } catch (error: IOException) {
        println("PeerBoundHttp: unpinned chain read ${NetworkUtils.lastOctetLabel(host)}:$tlsPort failed - ${error::class.simpleName}: ${error.message}")
        null
    } finally {
        stream.close()
    }
}

actual suspend fun peerConnectRefused(host: String, port: Int, timeoutMs: Long): Boolean = withContext(Dispatchers.IO) {
    if (com.fileapex.security.tls.PeerTlsRoutes.lookup(host, port)?.preamble?.isNotEmpty() == true) return@withContext false
    try {
        com.fileapex.network.loopback.connectTcp(host, port, timeoutMs.coerceIn(50L, 5_000L).toInt(), 0).close()
        false
    } catch (error: IOException) {
        val text = error.message.orEmpty()
        text.contains("refused", ignoreCase = true) || text.contains("ECONNREFUSED", ignoreCase = true)
    }
}

actual suspend fun peerHttpGet(host: String, port: Int, path: String, timeoutMs: Long): PeerBoundHttpResponse? =
    small("GET", host, port, path, null, null, timeoutMs)

actual suspend fun peerHttpPost(host: String, port: Int, path: String, body: String, contentType: String, timeoutMs: Long): PeerBoundHttpResponse? =
    small("POST", host, port, path, body, contentType, timeoutMs)

/** Opens the stream for an upload or download, or null when it cannot be reached; [PlainHttpGuard] keeps pinned-only routes off plain HTTP. */
private fun connectOrNull(host: String, port: Int, pathWithQuery: String, connectTimeoutMs: Long, idleMs: Long): PeerStream? {
    if (PlainHttpGuard.blocks(host, port, pathWithQuery)) return null
    return try {
        openPeerStream(host, port, connectTimeoutMs.coerceIn(250L, 30_000L).toInt(), idleMs.toInt())
    } catch (error: IOException) {
        println("PeerBoundHttp: connect ${NetworkUtils.lastOctetLabel(host)}:$port failed - ${error::class.simpleName}: ${error.message}")
        null
    }
}

private suspend fun uploadOver(
    stream: PeerStream,
    host: String,
    port: Int,
    pathWithQuery: String,
    contentType: String,
    contentLength: Long?,
    writeBody: suspend (PeerStream) -> Unit
): PeerBoundHttpResponse {
    val owner = currentCoroutineContext()[TransferOwner]?.id.orEmpty()
    TransferActivityGuard.trackTransferSocket(stream, owner)
    return try {
        stream.guarded {
            try {
                stream.write(HttpRequestWriter.head("POST", host, port, pathWithQuery, null, contentType, contentLength, chunked = contentLength == null))
                writeBody(stream)
                if (contentLength == null) stream.write(HttpRequestWriter.lastChunk)
                val reader = HttpResponseReader(stream)
                val head = reader.readHead()
                val bytes = ByteArrayCollector()
                reader.readBody(head, MAX_PEER_RESPONSE_BYTES.toLong()) { data, offset, length -> bytes.add(data, offset, length) }
                PeerBoundHttpResponse(head.status, bytes.toByteArray().decodeToString().trim(), head.headers)
            } catch (error: IOException) {
                if (TransferActivityGuard.transferCancelRequested(owner) || !currentCoroutineContext().isActive) throw CancellationException("transfer cancelled")
                throw error
            }
        }
    } finally {
        TransferActivityGuard.releaseTransferSocket(stream)
    }
}

actual suspend fun peerHttpUploadFromChannel(
    host: String,
    port: Int,
    pathWithQuery: String,
    contentType: String,
    chunks: ReceiveChannel<ByteArray>,
    connectTimeoutMs: Long,
    uploadIdleTimeoutMs: Long,
    contentLength: Long?
): PeerBoundHttpResponse? = withContext(TransferRuntime.outbound) {
    val idleMs = uploadIdleTimeoutMs.coerceIn(IDLE_MIN_MS, IDLE_MAX_MS)
    val stream = connectOrNull(host, port, pathWithQuery, connectTimeoutMs, idleMs) ?: return@withContext null
    uploadOver(stream, host, port, pathWithQuery, contentType, contentLength) { out ->
        for (chunk in chunks) {
            if (chunk.isEmpty()) continue
            out.write(if (contentLength == null) HttpRequestWriter.chunk(chunk, 0, chunk.size) else chunk)
        }
    }
}

actual suspend fun peerHttpUploadFromFile(
    host: String,
    port: Int,
    pathWithQuery: String,
    contentType: String,
    sourcePath: String,
    offset: Long,
    length: Long,
    connectTimeoutMs: Long,
    uploadIdleTimeoutMs: Long,
    onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)?
): PeerBoundHttpResponse? = withContext(TransferRuntime.outbound) {
    val idleMs = uploadIdleTimeoutMs.coerceIn(IDLE_MIN_MS, IDLE_MAX_MS)
    val stream = connectOrNull(host, port, pathWithQuery, connectTimeoutMs, idleMs) ?: return@withContext null
    val total = if (length >= 0L) offset + length else SocketFileStreamer.fileLength(sourcePath)
    var sent = offset
    val declared = length.takeIf { it >= 0L }
    uploadOver(stream, host, port, pathWithQuery, contentType, declared) { out ->
        SocketFileStreamer.streamFromOffset(sourcePath, offset, length) { buffer, read ->
            if (declared == null) out.write(HttpRequestWriter.chunk(buffer, 0, read)) else out.write(buffer, 0, read)
            sent += read
            onProgress?.invoke(sent, total)
        }
    }
}

actual suspend fun peerHttpGetStreaming(
    host: String,
    port: Int,
    pathWithQuery: String,
    connectTimeoutMs: Long,
    readIdleTimeoutMs: Long,
    onChunk: suspend (ByteArray, Int) -> Unit,
    onStatus: ((Int) -> Unit)?
): PeerBoundStreamResult? = withContext(TransferRuntime.outbound) {
    val idleMs = readIdleTimeoutMs.coerceIn(IDLE_MIN_MS, IDLE_MAX_MS)
    val stream = connectOrNull(host, port, pathWithQuery, connectTimeoutMs, idleMs) ?: return@withContext null
    stream.guarded {
        try {
            val resumeOffset = pathWithQuery.substringAfter("offset=", missingDelimiterValue = "").substringBefore('&').toLongOrNull()
            val head = StringBuilder(HttpRequestWriter.head("GET", host, port, pathWithQuery, "application/octet-stream", null, null, chunked = false).decodeToString())
            if (resumeOffset != null && resumeOffset > 0L) head.insert(head.length - 2, "Range: bytes=$resumeOffset-\r\n")
            stream.write(head.toString().encodeToByteArray())
            val reader = HttpResponseReader(stream)
            val response = reader.readHead()
            onStatus?.invoke(response.status)
            if (response.status in 200..299) {
                reader.readBody(response, Long.MAX_VALUE) { data, offset, length ->
                    if (offset == 0) onChunk(data, length) else onChunk(data.copyOfRange(offset, offset + length), length)
                }
            }
            PeerBoundStreamResult(response.status)
        } catch (error: IOException) {
            cancelledOrNull()?.let { throw it }
            throw error
        }
    }
}

actual fun sendWakeBroadcastOnPrimaryInterface() {}
