package com.fileapex.network.routes

import kotlinx.coroutines.IO
import com.fileapex.network.FileApexServer
import com.fileapex.network.RemoteDeletePolicy
import com.fileapex.network.RemoteFileManage
import com.fileapex.network.forgetListings
import com.fileapex.network.isDeletablePath
import com.fileapex.network.isPathAllowed
import com.fileapex.util.cancellableCatching
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Rename and move from a paired device: the same path and PIN rules as delete, and a drive root is never touched. */
internal fun Route.registerFileManageRoutes(server: FileApexServer) {
    post("/api/v1/files/rename") {
        cancellableCatching {
            val path = call.request.queryParameters["targetPath"]
            val name = call.request.queryParameters["newName"]
            if (path == null || name == null) return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            if (!server.isDeletablePath(path)) return@cancellableCatching call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
            if (server.denyPin(call)) return@cancellableCatching
            val outcome = withContext(Dispatchers.IO) { RemoteFileManage.rename(path, name, server::forgetListings) }
            call.answer(server, "rename", outcome)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/rename failed", error)
            call.respond(HttpStatusCode.InternalServerError, "rename_failed")
        }
    }
    post("/api/v1/files/move") {
        cancellableCatching {
            val source = call.request.queryParameters["sourcePath"]
            val directory = call.request.queryParameters["targetDirectory"]
            if (source == null || directory == null) return@cancellableCatching call.respond(HttpStatusCode.BadRequest)
            if (!server.isDeletablePath(source) || !server.isPathAllowed(directory)) {
                return@cancellableCatching call.respond(HttpStatusCode.Forbidden, "Path outside shared root")
            }
            if (server.denyPin(call)) return@cancellableCatching
            val outcome = withContext(Dispatchers.IO) { RemoteFileManage.move(source, directory, RemoteFileManage.Conflict.parse(call.request.queryParameters["onConflict"]), changed = server::forgetListings) }
            call.answer(server, "move", outcome)
        }.onFailure { error ->
            server.onLog("POST /api/v1/files/move failed", error)
            call.respond(HttpStatusCode.InternalServerError, "move_failed")
        }
    }
}

private suspend fun ApplicationCall.answer(server: FileApexServer, what: String, outcome: RemoteFileManage.Outcome) {
    when (outcome) {
        RemoteFileManage.Outcome.Done -> {
            server.onLog("Remote $what: 1 item", null)
            respondText("ok", io.ktor.http.ContentType.Text.Plain, HttpStatusCode.OK)
        }
        RemoteFileManage.Outcome.InvalidName -> respond(HttpStatusCode.BadRequest, RemoteFileManage.INVALID_NAME)
        RemoteFileManage.Outcome.Exists -> respond(HttpStatusCode.Conflict, RemoteFileManage.ALREADY_EXISTS)
        RemoteFileManage.Outcome.TrashUnavailable -> respond(HttpStatusCode.Conflict, RemoteDeletePolicy.TRASH_UNAVAILABLE)
        RemoteFileManage.Outcome.NotFound -> respond(HttpStatusCode.NotFound, RemoteFileManage.NOT_FOUND)
        RemoteFileManage.Outcome.IntoItself -> respond(HttpStatusCode.BadRequest, RemoteFileManage.INTO_ITSELF)
    }
}
