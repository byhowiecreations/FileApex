package com.fileapex.network.routes

import com.fileapex.data.db.isDockerNode
import com.fileapex.di.FileApexServices
import com.fileapex.domain.clipboard.ClipboardSendRequest
import com.fileapex.domain.clipboard.ClipboardSendResponse
import com.fileapex.i18n.AppI18n
import com.fileapex.network.FileApexServer
import com.fileapex.util.cancellableCatching
import com.fileapex.domain.clipboard.ClipboardRejectedException
import com.fileapex.domain.clipboard.ClipboardRejection
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

internal fun Route.registerClipboardRoutes(server: FileApexServer) {
    get("/api/v1/clipboard/status") {
        cancellableCatching {
            val settings = FileApexServices.settings
            val enabled = settings.clipboard.sharingEnabled.value
            val identity = server.identityProvider()
            val response = com.fileapex.domain.clipboard.ClipboardStatusResponse(
                sharingEnabled = enabled,
                deviceId = identity.deviceId,
                deviceName = identity.deviceName
            )
            call.respondText(
                text = server.json.encodeToString(com.fileapex.domain.clipboard.ClipboardStatusResponse.serializer(), response),
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.OK
            )
        }.onFailure { error ->
            server.onLog("GET /api/v1/clipboard/status failed", error)
            call.respond(HttpStatusCode.InternalServerError, "clipboard_status_failed")
        }
    }

    post("/api/v1/clipboard/opt-in-request") {
        cancellableCatching {
            val body = call.receiveBoundedText()
            val request = server.json.decodeFromString(com.fileapex.domain.clipboard.ClipboardOptInRequest.serializer(), body)
            val requester = FileApexServices.deviceRepository.getDevice(request.senderDeviceId.trim())
            if (requester == null || requester.isRemoved) {
                call.respond(HttpStatusCode.Forbidden, "clipboard_sender_unknown")
                return@cancellableCatching
            }
            val settings = FileApexServices.settings
            if (!settings.clipboard.sharingEnabled.value && !settings.clipboard.optInPromptShown.value) {
                request.pendingPayload?.let {
                    com.fileapex.domain.clipboard.ClipboardPendingOptInStore.setPending(it)
                }
                withContext(Dispatchers.Main) {
                    com.fileapex.platform.notifyClipboardOptInRequested(request.senderDeviceName)
                }
            }
            call.respond(HttpStatusCode.OK, "ok")
        }.onFailure { error ->
            server.onLog("POST /api/v1/clipboard/opt-in-request failed", error)
            call.respond(HttpStatusCode.InternalServerError, "opt_in_request_failed")
        }
    }

    get("/api/v1/clipboard/current") {
        cancellableCatching {
            val settings = FileApexServices.settings
            if (!settings.clipboard.sharingEnabled.value) {
                call.respondText("clipboard_disabled", status = HttpStatusCode.Forbidden)
                return@cancellableCatching
            }
            if (server.denyPin(call)) return@cancellableCatching
            // Never sent in the clear: sealed to the requesting paired device's recorded key.
            val requesterId = server.requesterDeviceId(call)
            val requester = requesterId.takeIf { it.isNotEmpty() }
                ?.let { FileApexServices.deviceRepository.getDevice(it) }
                ?.takeIf { !it.isRemoved }
            val requesterKey = requester?.let {
                com.fileapex.domain.clipboard.ClipboardShareCoordinator.recordedPeerPublicKey(it)
            }.orEmpty()
            if (requester == null || requesterKey.isEmpty()) {
                call.respond(HttpStatusCode.Forbidden, "clipboard_peer_unverified")
                return@cancellableCatching
            }
            val text = withContext(Dispatchers.Main) {
                com.fileapex.domain.clipboard.ClipboardShareCoordinator.currentClipboardPayloadOrNull().orEmpty()
            }
            val localId = server.identityProvider().deviceId
            val sealed = com.fileapex.domain.clipboard.ClipboardE2ee.encrypt(
                plaintext = text.encodeToByteArray(),
                localDeviceId = localId,
                peerDeviceId = requester.deviceId,
                peerPublicKeyBase64 = requesterKey
            )
            val reply = com.fileapex.domain.clipboard.ClipboardSendRequest(
                senderDeviceId = localId,
                senderDeviceName = server.identityProvider().deviceName,
                senderPublicKey = com.fileapex.domain.clipboard.ClipboardE2ee.publicKeyBase64(),
                ciphertext = sealed,
                capturedAtEpochMs = com.fileapex.util.TimeUtils.now()
            )
            call.respondText(
                text = server.json.encodeToString(com.fileapex.domain.clipboard.ClipboardSendRequest.serializer(), reply),
                contentType = ContentType.Application.Json
            )
        }.onFailure { error ->
            server.onLog("GET /api/v1/clipboard/current failed", error)
            call.respond(HttpStatusCode.InternalServerError, "clipboard_pull_failed")
        }
    }

    post("/api/v1/clipboard/send") {
        cancellableCatching {
            val settings = FileApexServices.settings
            if (!settings.clipboard.sharingEnabled.value) {
                call.respondText(
                    text = "clipboard_disabled",
                    status = HttpStatusCode.Forbidden
                )
                return@cancellableCatching
            }
            if (server.denyPin(call)) return@cancellableCatching
            val body = call.receiveBoundedText()
            val request = server.json.decodeFromString(ClipboardSendRequest.serializer(), body)
            if (request.ciphertext.isBlank() || request.senderPublicKey.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, "clipboard_ciphertext_required")
                return@cancellableCatching
            }
            withContext(Dispatchers.Main) {
                com.fileapex.domain.clipboard.ClipboardShareCoordinator.applyInbound(
                    senderDeviceId = request.senderDeviceId,
                    senderDeviceName = request.senderDeviceName,
                    senderPublicKey = request.senderPublicKey,
                    ciphertext = request.ciphertext,
                    capturedAtEpochMs = request.capturedAtEpochMs
                )
            }
            val response = ClipboardSendResponse(
                status = "ok",
                recipientDeviceName = server.identityProvider().deviceName
            )
            call.respondText(
                text = server.json.encodeToString(ClipboardSendResponse.serializer(), response),
                contentType = ContentType.Application.Json
            )
        }.onFailure { error ->
            if (error is RequestBodyTooLargeException) {
                call.respond(HttpStatusCode.PayloadTooLarge, "clipboard_too_large")
                return@onFailure
            }
            val (status, body) = clipboardFailureResponse(error)
            if (status == HttpStatusCode.InternalServerError) server.onLog("POST /api/v1/clipboard/send failed", error)
            call.respond(status, body)
        }
    }

    listOf("/", "/share").forEach { path ->
        get(path) { if (WebIntakeGuard.check(call)) call.respondText(FileApexServer.webShareHtml(), ContentType.Text.Html) }
    }

    // The browser share page needs a picker, so it gets names and ids only; the full roster needs a paired device.
    get("/api/v1/web/devices") {
        if (!WebIntakeGuard.check(call)) return@get
        cancellableCatching {
            val online = server.onlineDeviceIds()
            val names = withContext(Dispatchers.IO) { server.onListDevices() }
                .filter { !it.isRemoved }
                .map {
                    """{"deviceId":${server.json.encodeToString(it.deviceId)},"deviceName":${server.json.encodeToString(it.deviceName)},"docker":${it.isDockerNode()},"online":${it.deviceId in online}}"""
                }
            call.respondText("[" + names.joinToString(",") + "]", ContentType.Application.Json)
        }.onFailure { error ->
            server.onLog("GET /api/v1/web/devices failed", error)
            call.respond(HttpStatusCode.InternalServerError, "devices_failed")
        }
    }

    post("/api/v1/web/send-clipboard") {
        if (!WebIntakeGuard.check(call)) return@post
        cancellableCatching {
            val body = call.receiveBoundedText()
            val jsonObj = server.json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject
            val targetDeviceId = jsonObj?.get("targetDeviceId")?.let {
                (it as? kotlinx.serialization.json.JsonPrimitive)?.content
            }.orEmpty()
            val text = jsonObj?.get("text")?.let {
                (it as? kotlinx.serialization.json.JsonPrimitive)?.content
            }.orEmpty()

            if (targetDeviceId.isBlank() || text.isBlank()) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    """{"status":"error","message":"Target device and text are required"}"""
                )
                return@cancellableCatching
            }

            val devices = withContext(Dispatchers.IO) { server.onListDevices() }
            val targetDevice = devices.firstOrNull { it.deviceId == targetDeviceId }
            if (targetDevice == null) {
                val missing = server.json.encodeToString(AppI18n.t("web_share_target_not_found"))
                call.respondText(
                    """{"status":"error","message":$missing}""",
                    ContentType.Application.Json,
                    HttpStatusCode.NotFound
                )
                return@cancellableCatching
            }

            val result = com.fileapex.domain.clipboard.ClipboardShareCoordinator.sendPlaintextToDevice(
                deviceId = targetDeviceId,
                text = text
            )
            val respJson = server.json.encodeToString(ClipboardSendResponse.serializer(), result)
            call.respondText(respJson, ContentType.Application.Json)
        }.onFailure { error ->
            server.onLog("POST /api/v1/web/send-clipboard failed", error)
            val safeMsg = server.json.encodeToString(AppI18n.t("web_share_failed"))
            call.respondText(
                """{"status":"error","message":$safeMsg}""",
                ContentType.Application.Json,
                HttpStatusCode.InternalServerError
            )
        }
    }
}

/** The status and body a peer sees for a refused or failed clipboard push. */
internal fun clipboardFailureResponse(error: Throwable): Pair<HttpStatusCode, String> {
    val reason = (error as? ClipboardRejectedException)?.reason
        ?: return HttpStatusCode.InternalServerError to "clipboard_failed"
    return when (reason) {
        ClipboardRejection.Disabled -> HttpStatusCode.Forbidden to "clipboard_disabled"
        ClipboardRejection.SenderUnknown,
        ClipboardRejection.SenderUnverified -> HttpStatusCode.Forbidden to "clipboard_sender_unverified"
        ClipboardRejection.Expired -> HttpStatusCode.BadRequest to "clipboard_expired"
        ClipboardRejection.PayloadMissing,
        ClipboardRejection.EmptyText -> HttpStatusCode.BadRequest to "clipboard_ciphertext_required"
    }
}
