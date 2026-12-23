package com.fileapex.network.routes

import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.TransferResumeProtocol
import com.fileapex.network.TransferRuntime
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** Answers with the byte range the call asks for; the caller has checked that [pathStr] is shared. */
internal suspend fun ApplicationCall.respondFileRange(pathStr: String) {
    val filePath = Path(pathStr)

    val fileMetadata = SystemFileSystem.metadataOrNull(filePath)
    if (SystemFileSystem.exists(filePath) && fileMetadata?.isDirectory != true) {
        val fileSize = fileMetadata?.size?.coerceAtLeast(0L) ?: 0L
        val offset = TransferResumeProtocol.parseByteOffset(
            queryOffset = request.queryParameters[TransferResumeProtocol.OFFSET_QUERY],
            rangeHeader = request.headers[HttpHeaders.Range]
        )
        if (offset > fileSize) {
            response.header(HttpHeaders.ContentRange, "bytes */$fileSize")
            respond(HttpStatusCode.RequestedRangeNotSatisfiable)
            return
        }
        val requestedLength = request.queryParameters[TransferResumeProtocol.LENGTH_QUERY]
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
        val toEnd = (fileSize - offset).coerceAtLeast(0L)
        val remaining = requestedLength?.coerceAtMost(toEnd) ?: toEnd
        val partial = offset > 0L || remaining < fileSize
        response.header(HttpHeaders.AcceptRanges, "bytes")
        if (partial && remaining > 0L) {
            val endInclusive = offset + remaining - 1L
            response.header(
                HttpHeaders.ContentRange,
                "bytes $offset-$endInclusive/$fileSize"
            )
        }
        if (remaining == 0L) {
            respond(if (partial) HttpStatusCode.PartialContent else HttpStatusCode.OK)
            return
        }
        respondBytesWriter(
            contentType = ContentType.Application.OctetStream,
            status = if (partial) HttpStatusCode.PartialContent else HttpStatusCode.OK,
            contentLength = remaining
        ) {
            withContext(TransferRuntime.inbound) {
                SocketFileStreamer.streamFromOffset(pathStr, offset, byteLimit = remaining) { buffer, length ->
                    writeFully(buffer, 0, length)
                }
            }
        }
    } else {
        respond(HttpStatusCode.NotFound)
    }
}
