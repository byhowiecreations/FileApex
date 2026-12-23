package com.fileapex.network.routes

import com.fileapex.io.*
import com.fileapex.concurrent.withLock
import com.fileapex.network.FileApexServer
import com.fileapex.network.isPathAllowed
import com.fileapex.network.sharedPath
import com.fileapex.network.targetPathParam
import com.fileapex.network.InFlightSegmentBytes
import com.fileapex.network.RangeLedger
import com.fileapex.network.ReceiverCancelRegistry
import com.fileapex.network.ResumeOffsetResponse
import com.fileapex.network.SegmentStateResponse
import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.TransferCapabilities
import com.fileapex.network.TransferRanges
import com.fileapex.network.TransferResumeProtocol
import com.fileapex.network.TransferRuntime
import com.fileapex.network.TransferTransactionJournal
import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.notifyFilesReceived
import com.fileapex.platform.releaseLocalFile
import com.fileapex.platform.withLocalFile
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun Route.registerFileRoutes(server: FileApexServer) {
    get("/api/v1/files/stream") {
        cancellableCatching {
            if (server.denyPin(call)) return@cancellableCatching
            val rawPath = call.request.queryParameters["path"].orEmpty().trim()
            if (rawPath.isBlank()) {
                return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            }
            val pathStr = server.sharedPath(rawPath)
            if (!server.isPathAllowed(pathStr)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            // A peer asks for one file in several ranges, so the export stays for the next one; the cache limit removes it later.
            withLocalFile(pathStr, release = { releaseLocalFile(it, keep = true) }) { call.respondFileRange(pathStr) }
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/stream failed", error)
            call.respond(HttpStatusCode.InternalServerError, "stream_failed")
        }
    }

    get("/api/v1/files/resume") {
        cancellableCatching {
            val preferredPathStr = server.targetPathParam(call)
                ?: return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            if (!server.isPathAllowed(preferredPathStr)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            val expectedSize = call.request.queryParameters[TransferResumeProtocol.EXPECTED_SIZE_QUERY]
                ?.toLongOrNull()
                ?: 0L
            val txId = call.request.queryParameters[TransferResumeProtocol.TRANSACTION_ID_QUERY].orEmpty()
            val senderId = call.request.queryParameters["from"]
                ?: call.request.queryParameters[TransferResumeProtocol.SENDER_DEVICE_ID_QUERY]
                ?: ""
            val snapshot = TransferResumeProtocol.inspectIncoming(
                preferredPath = preferredPathStr,
                expectedSize = expectedSize,
                transactionId = txId,
                senderDeviceId = senderId,
                backup = call.request.queryParameters["backup"] == "1",
                expectedSha256 = call.request.queryParameters[TransferResumeProtocol.SHA256_QUERY]?.trim().orEmpty()
            )
            call.respondText(
                text = server.json.encodeToString(ResumeOffsetResponse.serializer(), snapshot),
                contentType = ContentType.Application.Json
            )
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/resume failed", error)
            call.respond(HttpStatusCode.InternalServerError, "resume_failed")
        }
    }

    post("/api/v1/files/upload") {
        cancellableCatching {
            // Browse/list/stream stay PIN-gated. Direct send (upload) is allowed
            // regardless of peer browse-lock state so Multi Copy / Send File work.
            val preferredPathStr = server.targetPathParam(call)
                ?: return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            if (!server.isPathAllowed(preferredPathStr)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            if (call.refusedWithoutSha256()) return@cancellableCatching
            val txId = call.request.queryParameters[TransferResumeProtocol.TRANSACTION_ID_QUERY].orEmpty()
            val txTimestamp = call.request.queryParameters[TransferResumeProtocol.TIMESTAMP_QUERY]?.toLongOrNull()
                ?: com.fileapex.util.TimeUtils.now()
            val senderId = call.request.queryParameters["from"]
                ?: call.request.queryParameters[TransferResumeProtocol.SENDER_DEVICE_ID_QUERY]
                ?: ""
            if (txId.isNotBlank() && TransferTransactionJournal.findCompleted(txId, senderId, 0L) != null) {
                server.onLog("TransferLog: upload skipped (already completed) txId=$txId sender=$senderId file=${logName(preferredPathStr)}", null)
                call.respondText("ok", ContentType.Text.Plain, HttpStatusCode.Created)
                return@cancellableCatching
            }
            // Folder backup (backup=1) replaces the earlier copy of a changed file in place and, arriving
            // in bulk, skips the per-file "received" alert. Every other upload never overwrites an
            // existing file: it collides like Finder/Files, name (1).ext.
            val backup = call.request.queryParameters["backup"] == "1"
            val targetPathStr = if (backup) preferredPathStr else UniqueFileNames.resolve(preferredPathStr)
            if (!server.isPathAllowed(targetPathStr)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            if (server.denyWrite(call, targetPathStr, backup)) return@cancellableCatching
            // One part per transaction: a retry resumes its own bytes, a different upload of the
            // same name never writes into it. Uploads with no transaction keep the shared path.
            val partPath = SocketFileStreamer.partPathFor(targetPathStr, txId)
            withContext(TransferRuntime.inbound) { server.sweepAbandonedParts(partPath) }
            val cancelKey = txId.ifBlank { partPath }
            if (ReceiverCancelRegistry.isCancelled(cancelKey)) {
                call.respond(HttpStatusCode.Gone, ReceiverCancelRegistry.CANCELLED_BODY)
                return@cancellableCatching
            }
            val sessionLength = call.request.headers["Content-Length"]?.toLongOrNull()
            val offset = TransferResumeProtocol.parseByteOffset(
                queryOffset = call.request.queryParameters[TransferResumeProtocol.OFFSET_QUERY],
                rangeHeader = null
            ).let { fromQuery ->
                if (fromQuery > 0L) {
                    fromQuery
                } else {
                    TransferResumeProtocol.parseContentRangeStart(
                        call.request.headers[HttpHeaders.ContentRange]
                    )
                }
            }
            val totalSize = TransferResumeProtocol.parseTotalSize(
                queryTotal = call.request.queryParameters[TransferResumeProtocol.TOTAL_SIZE_QUERY],
                contentRange = call.request.headers[HttpHeaders.ContentRange],
                sessionLength = sessionLength,
                offset = offset
            )
            val existingPart = SocketFileStreamer.fileLength(partPath)
            if (offset > existingPart) {
                server.onLog(
                    "upload resume gap file=${logName(partPath)} offset=$offset existing=$existingPart",
                    null
                )
                call.respond(HttpStatusCode.BadRequest, "resume_offset_invalid")
                return@cancellableCatching
            }
            val channel = call.receiveChannel()
            val uploadFileName = targetPathStr.substringAfterLast('/').substringAfterLast('\\')
            val trackedTotal = totalSize ?: sessionLength?.let { offset + it } ?: 0L
            val receivedOrCancelled = trackInboundUpload(uploadFileName, senderId, cancelKey, offset, trackedTotal) { onBytes ->
                receiveCancelable(cancelKey, partPath) {
                    server.receiveUploadBytes(channel, partPath, offset, sessionLength, onBytes)
                }
            }
            if (receivedOrCancelled == null) {
                call.respond(HttpStatusCode.Gone, ReceiverCancelRegistry.CANCELLED_BODY)
                return@cancellableCatching
            }
            val received: Long = receivedOrCancelled
            val totalReceived = offset + received
            val complete = when {
                received <= 0L && offset == 0L -> false
                totalSize != null -> totalReceived == totalSize
                sessionLength != null -> received == sessionLength
                else -> received > 0L
            }
            if (!complete) {
                val reason = if (totalReceived <= 0L) "upload_empty" else "upload_incomplete"
                server.onLog(
                    "upload paused file=${logName(partPath)} offset=$offset session=$received" +
                        (totalSize?.let { " total=$it" } ?: "") +
                        " reason=$reason",
                    null
                )
                if (totalReceived <= 0L) {
                    SocketFileStreamer.deleteQuietly(partPath)
                }
                call.respond(HttpStatusCode.BadRequest, reason)
                return@cancellableCatching
            }
            val expectedSha256 = call.request.queryParameters[TransferResumeProtocol.SHA256_QUERY]?.trim().orEmpty()
            val actualSha256 = if (expectedSha256.isEmpty()) null else com.fileapex.platform.fileDigest(partPath, -1L)
            if (expectedSha256.isNotEmpty() && (actualSha256 == null || !actualSha256.equals(expectedSha256, ignoreCase = true))) {
                server.onLog("upload checksum mismatch expected=$expectedSha256 got=$actualSha256", null)
                // A part that fails its hash is useless to resume: drop it so the retry starts clean.
                SocketFileStreamer.deleteQuietly(partPath)
                call.respond(HttpStatusCode.BadRequest, "checksum_mismatch")
                return@cancellableCatching
            }
            val finalPath = SocketFileStreamer.finalizePart(partPath, targetPathStr, overwrite = backup).also { File(it).parent?.let(server.localFiles::invalidateCache) }
            if (txId.isNotBlank()) {
                TransferTransactionJournal.recordCompleted(
                    transactionId = txId,
                    senderDeviceId = senderId,
                    targetPath = targetPathStr,
                    finalPath = finalPath,
                    byteSize = totalReceived,
                    timestampEpochMs = txTimestamp
                )
            }
            server.onLog(
                "TransferLog: [txId=$txId] sender=$senderId file=${logName(finalPath)} bytes=$totalReceived timestamp=$txTimestamp" +
                    (if (offset > 0L) " resumedFrom=$offset" else ""),
                null
            )
            call.respondText("ok", ContentType.Text.Plain, HttpStatusCode.Created)
            if (!backup) announceReceivedFile(server, finalPath, txId, txTimestamp, senderId)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/upload failed", error)
            call.respond(HttpStatusCode.InternalServerError, "upload_failed")
        }
    }

    registerFileMutationRoutes(server)
    registerFileDigestRoute(server)
    registerUploadCancelRoute(server)

    get("/api/v1/files/capabilities") {
        call.respondText(
            text = server.json.encodeToString(
                TransferCapabilities.serializer(),
                TransferCapabilities(rangedStream = true, segmentedUpload = true, backupSync = true, digest = true)
            ),
            contentType = ContentType.Application.Json
        )
    }

    get("/api/v1/files/segments") {
        cancellableCatching {
            val target = resolveSegmentTarget(server, call) ?: return@cancellableCatching
            if (ReceiverCancelRegistry.isCancelled(target.txId.ifBlank { target.partPath })) {
                call.respond(HttpStatusCode.Gone, ReceiverCancelRegistry.CANCELLED_BODY)
                return@cancellableCatching
            }
            val prepare = call.request.queryParameters[TransferResumeProtocol.PREPARE_QUERY] == "1"
            if (target.txId.isNotBlank() &&
                TransferTransactionJournal.findCompleted(target.txId, target.senderId, target.totalSize) != null
            ) {
                call.respondText(
                    text = server.json.encodeToString(
                        SegmentStateResponse.serializer(),
                        SegmentStateResponse(complete = true)
                    ),
                    contentType = ContentType.Application.Json
                )
                return@cancellableCatching
            }
            val ranges = withContext(TransferRuntime.inbound) {
                server.segmentRanges(target, prepare)
            }
            call.respondText(
                text = server.json.encodeToString(
                    SegmentStateResponse.serializer(),
                    SegmentStateResponse(
                        complete = false,
                        ranges = ranges,
                        inFlightBytes = InFlightSegmentBytes.sum(target.partPath)
                    )
                ),
                contentType = ContentType.Application.Json
            )
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/segments failed", error)
            call.respond(HttpStatusCode.InternalServerError, "segments_failed")
        }
    }

    post("/api/v1/files/upload-segment") {
        cancellableCatching {
            val target = resolveSegmentTarget(server, call) ?: return@cancellableCatching
            val cancelKey = target.txId.ifBlank { target.partPath }
            if (ReceiverCancelRegistry.isCancelled(cancelKey)) {
                call.respond(HttpStatusCode.Gone, ReceiverCancelRegistry.CANCELLED_BODY)
                return@cancellableCatching
            }
            val offset = call.request.queryParameters[TransferResumeProtocol.OFFSET_QUERY]?.toLongOrNull() ?: -1L
            val length = call.request.queryParameters[TransferResumeProtocol.LENGTH_QUERY]?.toLongOrNull() ?: -1L
            val sessionLength = call.request.headers["Content-Length"]?.toLongOrNull()
            if (offset < 0L || length <= 0L || offset + length > target.totalSize ||
                (sessionLength != null && sessionLength != length)
            ) {
                call.respond(HttpStatusCode.BadRequest, "segment_range_invalid")
                return@cancellableCatching
            }
            val channel = call.receiveChannel()
            ActiveSegmentWriters.enter(target.partPath)
            val receivedOrCancelled = try {
                InboundSegmentProgress.trackSegment(target.partPath, target.fileName, target.senderId, target.totalSize) { onBytes ->
                    receiveCancelable(cancelKey, target.partPath) {
                        server.receiveSegmentBytes(channel, target.partPath, target.totalSize, offset, length, onBytes)
                    }
                }
            } finally {
                ActiveSegmentWriters.exit(target.partPath)
            }
            if (receivedOrCancelled == null) {
                call.respond(HttpStatusCode.Gone, ReceiverCancelRegistry.CANCELLED_BODY)
                return@cancellableCatching
            }
            val received: Long = receivedOrCancelled
            if (received != length) {
                server.onLog(
                    "segment paused file=${logName(target.partPath)} offset=$offset got=$received want=$length",
                    null
                )
                call.respond(HttpStatusCode.BadRequest, "segment_incomplete")
                return@cancellableCatching
            }
            call.respondText("ok", ContentType.Text.Plain, HttpStatusCode.OK)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/upload-segment failed", error)
            call.respond(HttpStatusCode.InternalServerError, "segment_failed")
        }
    }

    post("/api/v1/files/upload-complete") {
        cancellableCatching {
            if (call.refusedWithoutSha256()) return@cancellableCatching
            val target = resolveSegmentTarget(server, call) ?: return@cancellableCatching
            val txTimestamp = call.request.queryParameters[TransferResumeProtocol.TIMESTAMP_QUERY]?.toLongOrNull()
                ?: com.fileapex.util.TimeUtils.now()
            var checksumFailed = false
            val finalPath = finalizeLockFor(target.partPath).withLock {
                if (target.txId.isNotBlank() &&
                    TransferTransactionJournal.findCompleted(target.txId, target.senderId, target.totalSize) != null
                ) {
                    return@withLock ""
                }
                withContext(TransferRuntime.inbound) {
                    val ranges = RangeLedger.read(target.partPath, target.totalSize)
                    val onDisk = SocketFileStreamer.fileLength(target.partPath)
                    if (!TransferRanges.covers(ranges, target.totalSize) || onDisk != target.totalSize) {
                        return@withContext null
                    }
                    val expectedSha256 = call.request.queryParameters[TransferResumeProtocol.SHA256_QUERY]?.trim().orEmpty()
                    val actualSha256 = if (expectedSha256.isEmpty()) null else com.fileapex.platform.fileDigest(target.partPath, -1L)
                    if (expectedSha256.isNotEmpty() && (actualSha256 == null || !actualSha256.equals(expectedSha256, ignoreCase = true))) {
                        server.onLog("upload-complete checksum mismatch expected=$expectedSha256 got=$actualSha256", null)
                        checksumFailed = true
                        SocketFileStreamer.deleteQuietly(target.partPath)
                        RangeLedger.delete(target.partPath)
                        return@withContext null
                    }
                    val finalized = SocketFileStreamer.finalizePart(target.partPath, target.resolvedPath).also { File(it).parent?.let(server.localFiles::invalidateCache) }
                    RangeLedger.delete(target.partPath)
                    if (target.txId.isNotBlank()) {
                        TransferTransactionJournal.recordCompleted(
                            transactionId = target.txId,
                            senderDeviceId = target.senderId,
                            targetPath = target.resolvedPath,
                            finalPath = finalized,
                            byteSize = target.totalSize,
                            timestampEpochMs = txTimestamp
                        )
                    }
                    finalized
                }
            }
            if (checksumFailed) {
                call.respond(HttpStatusCode.BadRequest, "checksum_mismatch")
                return@cancellableCatching
            }
            when {
                finalPath == null -> {
                    call.respond(HttpStatusCode.Conflict, "segments_missing")
                }
                finalPath.isEmpty() -> {
                    call.respondText("ok", ContentType.Text.Plain, HttpStatusCode.Created)
                }
                else -> {
                    server.onLog(
                        "TransferLog: [txId=${target.txId}] sender=${target.senderId} file=${logName(finalPath)} " +
                            "bytes=${target.totalSize} timestamp=$txTimestamp segmented=true",
                        null
                    )
                    call.respondText("ok", ContentType.Text.Plain, HttpStatusCode.Created)
                    announceReceivedFile(server, finalPath, target.txId, txTimestamp, target.senderId)
                }
            }
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/upload-complete failed", error)
            call.respond(HttpStatusCode.InternalServerError, "complete_failed")
        }
    }

    post("/api/v1/files/mkdir") {
        cancellableCatching {
            val pathStr = server.targetPathParam(call)
                ?: return@cancellableCatching call.respond(HttpStatusCode.BadRequest, "Missing targetPath")
            if (!server.isPathAllowed(pathStr)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            if (server.denyWrite(call, pathStr)) return@cancellableCatching
            val dir = File(pathStr)
            dir.mkdirs().also { dir.parent?.let(server.localFiles::invalidateCache) }
            call.respondText("ok", ContentType.Text.Plain, HttpStatusCode.Created)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/mkdir failed", error)
            call.respond(HttpStatusCode.InternalServerError, "mkdir_failed")
        }
    }
}

private fun announceReceivedFile(
    server: FileApexServer,
    finalPath: String,
    txId: String,
    txTimestamp: Long,
    senderId: String
) {
    val receivedName = finalPath
        .substringAfterLast('/')
        .substringAfterLast('\\')
    if (receivedName.isBlank()) return
    val uploadFile = File(finalPath)
    if (com.fileapex.update.BulletinApkUpdatePolicy.shouldAutoUpdateDirectFile(
            receivedName,
            uploadFile.length(),
            uploadFile.lastModified(),
            transactionId = txId
        )
    ) {
        val version = com.fileapex.update.BulletinApkUpdatePolicy.extractVersionFromApkName(receivedName) ?: "v0.0.0"
        server.serverScope.launch {
            kotlinx.coroutines.delay(200)
            com.fileapex.update.BulletinApkUpdateCoordinator.triggerDirectApkInstall(
                localPath = finalPath,
                version = version,
                fileName = receivedName,
                transactionId = txId,
                transactionTimestampEpochMs = txTimestamp,
                senderDeviceId = senderId
            )
        }
    } else {
        notifyFilesReceived(listOf(receivedName), listOf(finalPath))
    }
}
