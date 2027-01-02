package com.fileapex.network

import com.fileapex.domain.transfer.PeerTransferProbeResult
import com.fileapex.domain.transfer.PeerTransferStatus
import com.fileapex.util.cancellableCatching

private const val CANCEL_NOTICE_TIMEOUT_MS = 3_000L

/**
 * Tells the receiver that transfer [transactionId] to [remoteTargetPath] will not be resumed, so it drops what arrived.
 * A receiver that is gone, or too old to know the call, keeps the part until its own cleanup.
 * Returns false when it did not take the message.
 */
internal suspend fun FileApexClient.discardUpload(host: String, port: Int, remoteTargetPath: String, transactionId: String): Boolean =
    cancellableCatching("telling the receiver about a cancelled upload") {
        val path = queryPath(
            basePath = "/api/v1/files/upload-cancel",
            host = host,
            port = port,
            params = mapOf("targetPath" to remoteTargetPath, TransferResumeProtocol.TRANSACTION_ID_QUERY to transactionId)
        )
        requireSuccess(boundPost(host, port, path, body = "", contentType = "text/plain", timeoutMs = CANCEL_NOTICE_TIMEOUT_MS), "upload-cancel refused")
    }.isSuccess

/**
 * Probes the receiver over the existing authenticated channel for [transactionId]'s current status
 * so a stalled sender can distinguish offline links from peer-cancelled or already-completed transfers.
 */
internal suspend fun FileApexClient.queryTransferState(
    host: String,
    port: Int,
    transactionId: String
): PeerTransferProbeResult {
    if (transactionId.isBlank()) return PeerTransferProbeResult.OfflineOrUnreachable
    val response = cancellableCatching("probing peer transfer state") {
        PeerLanHttpPolicy.ensureRoute(host)
        val path = withSenderQuery(
            queryPath(
                basePath = "/api/v1/files/transfer-state",
                host = host,
                port = port,
                params = mapOf(TransferResumeProtocol.TRANSACTION_ID_QUERY to transactionId)
            )
        )
        boundGet(host, port, path, timeoutMs = CANCEL_NOTICE_TIMEOUT_MS)
    }.getOrNull() ?: return PeerTransferProbeResult.OfflineOrUnreachable
    if (response.statusCode !in 200..299) return PeerTransferProbeResult.Reached(PeerTransferStatus.Unknown)
    val parsed = cancellableCatching("decoding peer transfer state") {
        json.decodeFromString(TransferPeerStateResponse.serializer(), response.body)
    }.getOrNull() ?: return PeerTransferProbeResult.Reached(PeerTransferStatus.Unknown)
    return PeerTransferProbeResult.Reached(PeerTransferStatus.fromWire(parsed.status))
}
