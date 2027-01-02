package com.fileapex.network.routes

import com.fileapex.io.*
import com.fileapex.network.FileApexServer
import com.fileapex.network.isPathAllowed
import com.fileapex.network.sharedPath
import com.fileapex.network.targetPathParam
import com.fileapex.network.TransferCapabilities
import com.fileapex.platform.releaseLocalFile
import com.fileapex.platform.withLocalFile
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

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

    registerUploadRoutes(server)
    registerFileMutationRoutes(server)
    registerFileDigestRoute(server)
    registerUploadCancelRoute(server)
    registerTransferStateRoute(server)

    get("/api/v1/files/capabilities") {
        call.respondText(
            text = server.json.encodeToString(
                TransferCapabilities.serializer(),
                TransferCapabilities(rangedStream = true, segmentedUpload = true, backupSync = true, digest = true)
            ),
            contentType = ContentType.Application.Json
        )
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
