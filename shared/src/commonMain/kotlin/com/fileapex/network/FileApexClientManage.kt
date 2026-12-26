package com.fileapex.network

import com.fileapex.data.files.NameConflictChoice
import com.fileapex.i18n.AppI18n

/** Deletes [remotePath] on the peer. The peer's owner must have remote deletion switched on. [permanent] is only sent after the peer said its trash is unavailable. Returns a token for [restoreRemote], or null when the item cannot come back. */
suspend fun FileApexClient.deleteRemote(host: String, port: Int, remotePath: String, permanent: Boolean = false): String? {
    val response = boundPost(
        host = host,
        port = port,
        pathWithQuery = queryPath(
            basePath = "/api/v1/files/delete",
            host = host,
            port = port,
            params = if (permanent) mapOf("targetPath" to remotePath, "permanent" to "true") else mapOf("targetPath" to remotePath)
        ),
        body = "",
        contentType = "text/plain",
        timeoutMs = FileApexClient.PEER_REQUEST_TIMEOUT_MS
    )
    when {
        response.statusCode == 409 && response.body.trim() == RemoteDeletePolicy.TRASH_UNAVAILABLE ->
            throw RemoteTrashUnavailableException(AppI18n.t("remote_trash_unavailable"))
        response.statusCode == 403 -> error(AppI18n.t("pin_required_open_device"))
        // Peers older than this feature have no such route.
        response.statusCode == 404 || response.statusCode == 405 -> error(AppI18n.t("remote_delete_unsupported"))
    }
    requireSuccess(response, "Delete failed (${response.statusCode}): $remotePath")
    return response.body.trim().takeIf { it.startsWith(RemoteTrash.UNDO_PREFIX) }?.removePrefix(RemoteTrash.UNDO_PREFIX)
}

/** Brings back what [deleteRemote] gave [token] for. */
suspend fun FileApexClient.restoreRemote(host: String, port: Int, token: String) =
    manageRemote(host, port, "/api/v1/files/restore", mapOf("token" to token))

/** Renames [remotePath] on the peer to [newName] inside the same folder. */
suspend fun FileApexClient.renameRemote(host: String, port: Int, remotePath: String, newName: String) =
    manageRemote(host, port, "/api/v1/files/rename", mapOf("targetPath" to remotePath, "newName" to newName))

/** Moves [remotePath] on the peer into [destinationDirectory], an existing folder on the same peer. [onConflict] says what to do with a name the folder already has; none refuses. */
suspend fun FileApexClient.moveRemote(host: String, port: Int, remotePath: String, destinationDirectory: String, onConflict: NameConflictChoice? = null) =
    manageRemote(
        host, port, "/api/v1/files/move",
        buildMap {
            put("sourcePath", remotePath)
            put("targetDirectory", destinationDirectory)
            when (onConflict) {
                NameConflictChoice.Replace -> put("onConflict", "replace")
                NameConflictChoice.KeepBoth -> put("onConflict", "keepBoth")
                NameConflictChoice.Skip, null -> Unit
            }
        }
    )

private suspend fun FileApexClient.manageRemote(host: String, port: Int, basePath: String, params: Map<String, String>) {
    val response = boundPost(
        host = host,
        port = port,
        pathWithQuery = queryPath(basePath = basePath, host = host, port = port, params = params),
        body = "",
        contentType = "text/plain",
        timeoutMs = FileApexClient.PEER_REQUEST_TIMEOUT_MS
    )
    val reason = response.body.trim()
    when {
        response.statusCode == 403 -> error(AppI18n.t("pin_required_open_device"))
        response.statusCode == 404 && reason == RemoteFileManage.NOT_FOUND -> error(AppI18n.t("remote_item_missing"))
        response.statusCode == 404 && reason == RemoteTrash.UNDO_GONE -> error(AppI18n.t("remote_undo_gone"))
        // Peers older than this feature have no such route.
        response.statusCode == 404 || response.statusCode == 405 -> error(AppI18n.t("remote_manage_unsupported"))
        response.statusCode == 409 && reason == RemoteDeletePolicy.TRASH_UNAVAILABLE -> error(AppI18n.t("remote_replace_trash_unavailable"))
        response.statusCode == 409 -> error(AppI18n.t("remote_name_taken"))
        response.statusCode == 400 && reason == RemoteFileManage.INVALID_NAME -> error(AppI18n.t("remote_invalid_name"))
        response.statusCode == 400 && reason == RemoteFileManage.INTO_ITSELF -> error(AppI18n.t("remote_into_itself"))
    }
    requireSuccess(response, "Request failed (${response.statusCode}): $basePath")
}
