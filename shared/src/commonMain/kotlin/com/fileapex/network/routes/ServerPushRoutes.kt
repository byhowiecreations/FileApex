package com.fileapex.network.routes

import com.fileapex.network.FileApexServer
import com.fileapex.push.PushAddress
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

internal const val PUSH_ADDRESS_PATH = "/api/v1/push-address"

/** An iPhone tells where Apple delivers its notifications; stored under the id its certificate proved. */
internal fun Route.registerPushRoutes(server: FileApexServer) {
    post(PUSH_ADDRESS_PATH) {
        cancellableCatching {
            val from = server.pinnedPeerId(call)
            if (from == null) {
                call.respond(HttpStatusCode.Forbidden, "pinned_tls_required")
            } else {
                val address = server.json.decodeFromString(PushAddress.serializer(), call.receiveBoundedText(limit = MAX_PUSH_ADDRESS_BODY))
                require(address.isValid)
                server.storePushAddress(from, address)
                call.respondText(server.json.encodeToString(PushAddress.serializer(), address), ContentType.Application.Json)
            }
        }.onFailure { error ->
            server.onLog("POST $PUSH_ADDRESS_PATH failed - ${error::class.simpleName}", null)
            if (error is RequestBodyTooLargeException) call.respond(HttpStatusCode.PayloadTooLarge, "push_address_too_large")
            else call.respond(HttpStatusCode.BadRequest, "push_address_invalid")
        }
    }
}

private const val MAX_PUSH_ADDRESS_BODY = 1024L
