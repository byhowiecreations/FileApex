package com.fileapex.network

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
