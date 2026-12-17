package com.fileapex.network.routes

import com.fileapex.network.FileApexServer
import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.isPathAllowed
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_LIST_PAGE = 5_000

/** What a peer browses: the drives this device offers and the listing of a folder. */
internal fun Route.registerBrowseRoutes(server: FileApexServer) {
    get("/api/v1/files/volumes") {
        cancellableCatching {
            if (server.denyPin(call)) return@cancellableCatching
            val volumes = withContext(Dispatchers.IO) { server.sharedVolumes() }
            call.respondText(
                text = server.json.encodeToString(volumes),
                contentType = ContentType.Application.Json
            )
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/volumes failed", error)
            call.respond(HttpStatusCode.InternalServerError, "volumes_failed")
        }
    }

    get("/api/v1/files/list") {
        cancellableCatching {
            if (server.denyPin(call)) return@cancellableCatching
            val rawPath = call.request.queryParameters["path"].orEmpty().trim()
            val sharedRoot = server.identityProvider().rootPath
            val pathStr = if (rawPath.isBlank() || rawPath == "/" || rawPath == "\\") {
                sharedRoot
            } else {
                rawPath
            }
            if (!server.isPathAllowed(pathStr)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            val listing = withContext(Dispatchers.IO) {
                server.localFiles.listDirectory(pathStr)
            }.getOrElse { error ->
                val missing = error.message?.contains("does not exist") == true
                if (missing) {
                    call.respond(HttpStatusCode.NotFound)
                } else {
                    server.onLog("GET /api/v1/files/list failed", error)
                    call.respond(HttpStatusCode.BadRequest, "list_failed")
                }
                return@cancellableCatching
            }
            // Paged listing: encode one slice instead of the whole directory so a huge folder never
            // becomes a single multi-MB response. Clients without `limit` (older builds) get everything.
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, MAX_LIST_PAGE)
            val offset = call.request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val files = listing.files.filterNot { SocketFileStreamer.isTransferScratchFile(it.name) }
            val dirCount = listing.directories.size
            val total = dirCount + files.size
            val items = if (limit == null) {
                listing.directories + files
            } else {
                val end = minOf(total.toLong(), offset.toLong() + limit).toInt()
                if (offset >= total) {
                    emptyList()
                } else {
                    buildList(end - offset) {
                        for (i in offset until end) {
                            add(if (i < dirCount) listing.directories[i] else files[i - dirCount])
                        }
                    }
                }
            }
            call.respondText(
                text = server.json.encodeToString(items),
                contentType = ContentType.Application.Json
            )
        }.onFailure { error ->
            server.onLog("GET /api/v1/files/list failed", error)
            call.respond(HttpStatusCode.InternalServerError, "list_failed")
        }
    }
}
