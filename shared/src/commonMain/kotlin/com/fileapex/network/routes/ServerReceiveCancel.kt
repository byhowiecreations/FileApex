package com.fileapex.network.routes

import com.fileapex.concurrent.concurrentSet
import com.fileapex.io.File
import com.fileapex.io.parent
import com.fileapex.network.FileApexServer
import com.fileapex.network.RangeLedger
import com.fileapex.network.ReceiverCancelRegistry
import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.TransferPeerStateResponse
import com.fileapex.network.TransferResumeProtocol
import com.fileapex.network.TransferRuntime
import com.fileapex.network.TransferTransactionJournal
import com.fileapex.network.isPathAllowed
import com.fileapex.network.targetPathParam
import com.fileapex.domain.transfer.PeerTransferStatus
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Runs an inbound body write so the receiving user can cancel it from the live banner or queue, and the sender through
 * [registerUploadCancelRoute]. Returns null when either did (the key is then remembered so the sender stops retrying);
 * the part goes once this write has let go of it.
 */
private val activeInboundKeys = concurrentSet<String>()
private const val MAX_TRANSACTION_ID_LEN = 128

internal suspend fun <T> receiveCancelable(cancelKey: String, partPath: String, block: suspend () -> T): T? {
    val handle = Job(currentCoroutineContext()[Job])
    val unregister = TransferActivityGuard.registerCancelable(handle)
    if (cancelKey.isNotBlank()) activeInboundKeys += cancelKey
    try {
        return withContext(handle) { block() }.takeUnless { ReceiverCancelRegistry.isCancelled(cancelKey) }
    } catch (cancelled: CancellationException) {
        if (handle.isCancelled && currentCoroutineContext().isActive) {
            ReceiverCancelRegistry.mark(cancelKey)
            return null
        }
        throw cancelled
    } finally {
        if (cancelKey.isNotBlank()) activeInboundKeys -= cancelKey
        unregister()
        handle.complete()
        if (ReceiverCancelRegistry.isCancelled(cancelKey)) discardCancelledPart(partPath)
    }
}

private fun discardCancelledPart(partPath: String) {
    SocketFileStreamer.deleteQuietly(partPath)
    SocketFileStreamer.deleteQuietly(RangeLedger.ledgerPathFor(partPath))
}

/** The sender gave up on a transfer for good. Only parts that carry its own transaction id are removed. */
internal fun Route.registerUploadCancelRoute(server: FileApexServer) = post("/api/v1/files/upload-cancel") {
    cancellableCatching {
        val target = server.targetPathParam(call)
        val txId = call.request.queryParameters[TransferResumeProtocol.TRANSACTION_ID_QUERY].orEmpty().trim()
        val folder = target?.let { File(it).parent }
        if (folder == null || txId.isEmpty()) return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
        if (!server.isPathAllowed(target)) return@cancellableCatching call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
        if (server.denyWrite(call, target)) return@cancellableCatching
        ReceiverCancelRegistry.mark(txId)
        withContext(TransferRuntime.inbound) { SocketFileStreamer.discardTransfer(folder, txId) }
        call.respondText("ok")
    }.onFailure { error ->
        server.onLog("POST /api/v1/files/upload-cancel failed", error)
        call.respond(HttpStatusCode.InternalServerError, "cancel_failed")
    }
}

/** Reports whether a peer's transfer transaction is cancelled, completed, active, or unknown. */
internal fun Route.registerTransferStateRoute(server: FileApexServer) = get("/api/v1/files/transfer-state") {
    cancellableCatching {
        val txId = call.request.queryParameters[TransferResumeProtocol.TRANSACTION_ID_QUERY].orEmpty().trim()
        if (txId.isEmpty() || txId.length > MAX_TRANSACTION_ID_LEN || txId.any { it.isWhitespace() || it.isISOControl() }) {
            return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
        }
        val senderId = (call.request.queryParameters["from"]
            ?: call.request.queryParameters[TransferResumeProtocol.SENDER_DEVICE_ID_QUERY]).orEmpty().trim()
        val status = when {
            ReceiverCancelRegistry.isCancelled(txId) -> PeerTransferStatus.Cancelled
            TransferTransactionJournal.findCompleted(txId, senderId, 0L) != null -> PeerTransferStatus.Completed
            activeInboundKeys.contains(txId) -> PeerTransferStatus.Active
            else -> PeerTransferStatus.Unknown
        }
        call.respondText(
            server.json.encodeToString(
                TransferPeerStateResponse.serializer(),
                TransferPeerStateResponse(transactionId = txId, status = status.wireValue)
            ),
            ContentType.Application.Json
        )
    }.onFailure { error ->
        server.onLog("GET /api/v1/files/transfer-state failed", error)
        call.respond(HttpStatusCode.InternalServerError, "state_failed")
    }
}
