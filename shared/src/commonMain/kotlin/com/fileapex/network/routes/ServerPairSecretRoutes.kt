package com.fileapex.network.routes

import com.fileapex.membership.PairSecretMessage
import com.fileapex.network.FileApexServer
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

internal const val PAIR_SECRET_PATH = "/api/v1/pair/secret"

internal fun Route.registerPairSecretRoutes(server: FileApexServer) {
    post(PAIR_SECRET_PATH) {
        cancellableCatching {
            val from = server.pinnedPeerId(call)
            val agreement = server.pairSecrets()
            when {
                from == null -> call.respond(HttpStatusCode.Forbidden, "pinned_tls_required")
                agreement == null -> call.respond(HttpStatusCode.NotFound, "pair_secret_unavailable")
                else -> {
                    val message = server.json.decodeFromString(PairSecretMessage.serializer(), call.receiveBoundedText(limit = MAX_PAIR_SECRET_BODY))
                    val answer = agreement.handle(from, message)
                    if (answer == null) call.respond(HttpStatusCode.Conflict, "pair_secret_refused")
                    else call.respondText(server.json.encodeToString(PairSecretMessage.serializer(), answer), ContentType.Application.Json)
                }
            }
        }.onFailure { error ->
            server.onLog("POST $PAIR_SECRET_PATH failed - ${error::class.simpleName}", null)
            answerUnreadable(call, error)
        }
    }
}

/**
 * The member that proved itself with its pinned certificate on this connection. An Iroh stream proves its caller too, but
 * with a classical key exchange and without a pin, so nothing that must stay post-quantum is taken from it.
 */
internal suspend fun FileApexServer.pinnedPeerId(call: ApplicationCall): String? {
    val peer = bridgedPeer(call) ?: return null
    return peer.deviceId.takeIf { peer.pin.isNotBlank() && !peer.revokedOnly && !peer.pairingOnly && isRosterMember(it) }
}

private suspend fun answerUnreadable(call: ApplicationCall, error: Throwable) {
    if (error is RequestBodyTooLargeException) call.respond(HttpStatusCode.PayloadTooLarge, "pair_secret_too_large")
    else call.respond(HttpStatusCode.BadRequest, "pair_secret_invalid")
}

private const val MAX_PAIR_SECRET_BODY = 4L * 1024
