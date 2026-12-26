package com.fileapex.network.routes

import com.fileapex.network.FileApexServer
import com.fileapex.network.ReceiverCancelRegistry
import com.fileapex.network.ResumeOffsetResponse
import com.fileapex.network.SegmentStateResponse
import com.fileapex.network.TransferResumeProtocol
import com.fileapex.network.isPathAllowed
import com.fileapex.network.targetPathParam
import com.fileapex.platform.UniqueFileNames
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

/**
 * Receiving a file: whole in one request, or in segments that are completed at the end. Browsing stays behind the PIN,
 * a direct send does not, so Multi Copy and Send File work whatever the browse lock says.
 */
internal fun Route.registerUploadRoutes(server: FileApexServer) {
    get("/api/v1/files/resume") {
        cancellableCatching {
            val preferred = server.targetPathParam(call)
                ?: return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            if (!server.isPathAllowed(preferred)) return@cancellableCatching call.respondOutsideRoot()
            val expectedSize = call.request.queryParameters[TransferResumeProtocol.EXPECTED_SIZE_QUERY]?.toLongOrNull() ?: 0L
            val state = server.uploads.resumeState(preferred, call.inboundFile(preferred, expectedSize, call.isBackup()))
            call.respondText(server.json.encodeToString(ResumeOffsetResponse.serializer(), state), ContentType.Application.Json)
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/resume failed", error)
            call.respond(HttpStatusCode.InternalServerError, "resume_failed")
        }
    }

    post("/api/v1/files/upload") {
        cancellableCatching {
            val preferred = server.targetPathParam(call)
                ?: return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            if (!server.isPathAllowed(preferred)) return@cancellableCatching call.respondOutsideRoot()
            if (call.refusedWithoutSha256()) return@cancellableCatching
            val sessionLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            val contentRange = call.request.headers[HttpHeaders.ContentRange]
            val offset = TransferResumeProtocol.parseByteOffset(call.request.queryParameters[TransferResumeProtocol.OFFSET_QUERY], null)
                .takeIf { it > 0L } ?: TransferResumeProtocol.parseContentRangeStart(contentRange)
            val totalSize = TransferResumeProtocol.parseTotalSize(
                call.request.queryParameters[TransferResumeProtocol.TOTAL_SIZE_QUERY], contentRange, sessionLength, offset
            )
            val file = call.inboundFile(preferred, totalSize, call.isBackup())
            if (server.uploads.isStored(file)) {
                server.onLog("TransferLog: upload skipped (already completed) txId=${file.txId} sender=${file.senderId} file=${file.fileName}", null)
                return@cancellableCatching call.respondUpload(server, UploadResult.AlreadyStored)
            }
            if (!server.isPathAllowed(file.targetPath)) return@cancellableCatching call.respondOutsideRoot()
            if (server.denyWrite(call, file.targetPath, file.backup)) return@cancellableCatching
            call.respondUpload(server, server.uploads.receiveWhole(file, call.receiveChannel(), offset, sessionLength))
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/upload failed", error)
            call.respond(HttpStatusCode.InternalServerError, "upload_failed")
        }
    }

    get("/api/v1/files/segments") {
        cancellableCatching {
            val file = call.segmentedFile(server) ?: return@cancellableCatching
            val prepare = call.request.queryParameters[TransferResumeProtocol.PREPARE_QUERY] == "1"
            val state = server.uploads.segmentState(file, prepare)
                ?: return@cancellableCatching call.respondUpload(server, UploadResult.Cancelled)
            call.respondText(server.json.encodeToString(SegmentStateResponse.serializer(), state), ContentType.Application.Json)
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/segments failed", error)
            call.respond(HttpStatusCode.InternalServerError, "segments_failed")
        }
    }

    post("/api/v1/files/upload-segment") {
        cancellableCatching {
            val file = call.segmentedFile(server) ?: return@cancellableCatching
            val offset = call.request.queryParameters[TransferResumeProtocol.OFFSET_QUERY]?.toLongOrNull() ?: -1L
            val length = call.request.queryParameters[TransferResumeProtocol.LENGTH_QUERY]?.toLongOrNull() ?: -1L
            val sessionLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            val result = if (sessionLength != null && sessionLength != length) {
                UploadResult.Refused(UploadRefusal.SegmentRangeInvalid)
            } else {
                server.uploads.receiveSegment(file, call.receiveChannel(), offset, length)
            }
            call.respondUpload(server, result)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/upload-segment failed", error)
            call.respond(HttpStatusCode.InternalServerError, "segment_failed")
        }
    }

    post("/api/v1/files/upload-complete") {
        cancellableCatching {
            if (call.refusedWithoutSha256()) return@cancellableCatching
            val file = call.segmentedFile(server) ?: return@cancellableCatching
            call.respondUpload(server, server.uploads.completeSegments(file))
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/upload-complete failed", error)
            call.respond(HttpStatusCode.InternalServerError, "complete_failed")
        }
    }
}

private fun ApplicationCall.isBackup(): Boolean = request.queryParameters["backup"] == "1"

/** Only a backup may land on an existing file; every other upload takes the next free name, like a file manager. */
private fun ApplicationCall.inboundFile(preferredPath: String, totalSize: Long?, backup: Boolean) = InboundFile(
    targetPath = if (backup) preferredPath else UniqueFileNames.resolve(preferredPath),
    totalSize = totalSize,
    txId = request.queryParameters[TransferResumeProtocol.TRANSACTION_ID_QUERY].orEmpty(),
    senderId = request.queryParameters["from"] ?: request.queryParameters[TransferResumeProtocol.SENDER_DEVICE_ID_QUERY] ?: "",
    sha256 = request.queryParameters[TransferResumeProtocol.SHA256_QUERY]?.trim().orEmpty(),
    sentAtEpochMs = request.queryParameters[TransferResumeProtocol.TIMESTAMP_QUERY]?.toLongOrNull() ?: TimeUtils.now(),
    backup = backup,
    modifiedEpochMs = request.queryParameters[TransferResumeProtocol.MODIFIED_QUERY]?.toLongOrNull() ?: 0L
)

/** Null when the request was already refused. */
private suspend fun ApplicationCall.segmentedFile(server: FileApexServer): InboundFile? {
    val preferred = server.targetPathParam(this)?.takeIf { it.isNotBlank() }
    val totalSize = request.queryParameters[TransferResumeProtocol.TOTAL_SIZE_QUERY]?.toLongOrNull()
    if (preferred == null || totalSize == null || totalSize <= 0L) {
        respond(HttpStatusCode.BadRequest, "segment_target_invalid")
        return null
    }
    if (server.isPathAllowed(preferred)) {
        val file = inboundFile(preferred, totalSize, backup = false)
        if (server.isPathAllowed(file.targetPath)) return file.takeUnless { server.denyWrite(this, file.targetPath) }
    }
    respondOutsideRoot()
    return null
}

private suspend fun ApplicationCall.respondOutsideRoot() = respond(HttpStatusCode.Forbidden, "Path outside shared root")

private suspend fun ApplicationCall.respondUpload(server: FileApexServer, result: UploadResult) {
    when (result) {
        is UploadResult.Stored -> {
            respondText("ok", ContentType.Text.Plain, HttpStatusCode.Created)
            server.uploads.announce(result)
        }
        UploadResult.AlreadyStored -> respondText("ok", ContentType.Text.Plain, HttpStatusCode.Created)
        UploadResult.SegmentWritten -> respondText("ok", ContentType.Text.Plain, HttpStatusCode.OK)
        UploadResult.Cancelled -> respond(HttpStatusCode.Gone, ReceiverCancelRegistry.CANCELLED_BODY)
        is UploadResult.Refused -> respond(
            when (result.reason) {
                UploadRefusal.SegmentsMissing, UploadRefusal.Superseded -> HttpStatusCode.Conflict
                else -> HttpStatusCode.BadRequest
            },
            result.reason.code
        )
    }
}
