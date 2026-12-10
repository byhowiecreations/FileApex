package com.fileapex.network.routes

import com.fileapex.network.TransferResumeProtocol
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond

private const val SHA256_REQUIRED = "sha256_required"

/** A write without the sender's whole-file hash is refused before any body is read. */
internal suspend fun ApplicationCall.refusedWithoutSha256(): Boolean {
    if (!request.queryParameters[TransferResumeProtocol.SHA256_QUERY].isNullOrBlank()) return false
    respond(HttpStatusCode.BadRequest, SHA256_REQUIRED)
    return true
}

/** Logs carry the file name only: a full path names folders on this device. */
internal fun logName(path: String): String = path.substringAfterLast('/').substringAfterLast('\\')

