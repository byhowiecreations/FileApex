package com.fileapex.network.routes

import kotlinx.coroutines.IO
import com.fileapex.network.FileApexServer
import com.fileapex.network.forgetListings
import com.fileapex.network.isDeletablePath
import com.fileapex.network.RemoteDeletePolicy
import com.fileapex.network.RemoteTrash
import com.fileapex.network.RenameDeviceRequest
import com.fileapex.network.SocketFileStreamer
import com.fileapex.util.PathUtils
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.fileapex.util.cancellableCatching

/**
 * With a Browse PIN set, only the receive folder and the folders by file type take files without it. Writing anywhere else, replacing files
 * (backup) and deleting need the PIN, because a paired device is not the same as someone who knows the PIN.
 */
private fun FileApexServer.writeNeedsPin(absolutePath: String, backup: Boolean): Boolean {
    if (!pinSettings().requiredEnabled.value) return false
    if (backup) return true
    if (com.fileapex.platform.DownloadsPaths.isTypeLanding(absolutePath)) return false
    val inbox = receiveFolder()
    if (inbox.isBlank() || PathUtils.normalize(inbox) == "/") return true
    return !PathUtils.isWithinRoot(PathUtils.normalize(absolutePath), inbox)
}

/** Answers 403 pin_required, 429 for a locked-out peer, or 507 when the disk would be left under the reserve, and returns true when the write must not go ahead. */
internal suspend fun FileApexServer.denyWrite(call: ApplicationCall, absolutePath: String, backup: Boolean = false): Boolean {
    if (writeNeedsPin(absolutePath, backup) && denyPin(call)) return true
    val incoming = call.request.headers[io.ktor.http.HttpHeaders.ContentLength]?.toLongOrNull() ?: 0L
    if (SocketFileStreamer.hasRoomFor(absolutePath, incoming)) return false
    call.respond(HttpStatusCode.InsufficientStorage, "insufficient_storage")
    return true
}

/** Delete, rename and move: the routes that change files already on the device. */
internal fun Route.registerFileMutationRoutes(server: FileApexServer) {
    registerFileManageRoutes(server)
    post("/api/v1/files/delete") {
        cancellableCatching {
            val path = call.request.queryParameters["targetPath"]
                ?: return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            if (!server.isDeletablePath(path)) {
                call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
                return@cancellableCatching
            }
            if (server.denyPin(call)) return@cancellableCatching
            val permanent = call.request.queryParameters["permanent"] == "true"
            val sender = server.authenticatedPeerId(call)
            val result = withContext(Dispatchers.IO) { server.remoteTrash.delete(path, permanent, sender, server::forgetListings) }
            if (result.outcome == RemoteDeletePolicy.Outcome.TrashUnavailable) {
                call.respond(HttpStatusCode.Conflict, RemoteDeletePolicy.TRASH_UNAVAILABLE)
                return@cancellableCatching
            }
            server.onLog("Remote delete: 1 item", null)
            call.respondText(result.undoToken?.let { RemoteTrash.UNDO_PREFIX + it } ?: "ok", io.ktor.http.ContentType.Text.Plain, HttpStatusCode.OK)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/delete failed", error)
            call.respond(HttpStatusCode.InternalServerError, "delete_failed")
        }
    }
    post("/api/v1/files/restore") {
        cancellableCatching {
            val token = call.request.queryParameters["token"].orEmpty()
            if (server.denyPin(call)) return@cancellableCatching
            val sender = server.authenticatedPeerId(call)
            val restored = sender != null && withContext(Dispatchers.IO) { server.remoteTrash.restore(sender, token) }
            if (!restored) return@cancellableCatching call.respond(HttpStatusCode.NotFound, RemoteTrash.UNDO_GONE)
            server.onLog("Remote delete undone: 1 item", null)
            call.respondText("ok", io.ktor.http.ContentType.Text.Plain, HttpStatusCode.OK)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/restore failed", error)
            call.respond(HttpStatusCode.InternalServerError, "restore_failed")
        }
    }
}

/** A rename is only taken from the paired device that proved who it is, under its own id and with a valid name. */
internal suspend fun FileApexServer.denyRename(call: ApplicationCall, request: RenameDeviceRequest, name: String): Boolean {
    val sender = authenticatedPeerId(call)
    val claimedBy = request.renamedByDeviceId.trim()
    val (status, reason) = when {
        sender == null || (claimedBy.isNotEmpty() && claimedBy != sender) -> HttpStatusCode.Forbidden to "peer_identity_mismatch"
        com.fileapex.domain.device.DeviceNameCoordinator.validate(name) != null -> HttpStatusCode.BadRequest to "invalid_name"
        else -> return false
    }
    call.respond(status, reason)
    return true
}
