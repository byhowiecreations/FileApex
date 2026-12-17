package com.fileapex.network.routes

import com.fileapex.network.FileApexServer
import com.fileapex.network.isPathAllowed
import com.fileapex.network.TransferRuntime
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** The source's whole-file SHA-256, so a puller or relay can verify the bytes before they become a file. */
internal fun Route.registerFileDigestRoute(server: FileApexServer) {
    get("/api/v1/files/digest") {
        cancellableCatching {
            if (server.denyPin(call)) return@cancellableCatching
            val pathStr = call.request.queryParameters["path"].orEmpty().trim()
            if (pathStr.isBlank()) {
                return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            }
            if (!server.isPathAllowed(pathStr)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            val metadata = SystemFileSystem.metadataOrNull(Path(pathStr))
            if (metadata == null || metadata.isDirectory) {
                return@cancellableCatching call.respond(HttpStatusCode.NotFound)
            }
            val digest = withContext(TransferRuntime.inbound) { com.fileapex.platform.fileDigest(pathStr, -1L) }
            if (digest == null) {
                call.respond(HttpStatusCode.InternalServerError, "digest_failed")
            } else {
                call.respondText(digest, ContentType.Text.Plain)
            }
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/digest failed", error)
            call.respond(HttpStatusCode.InternalServerError, "digest_failed")
        }
    }
}
