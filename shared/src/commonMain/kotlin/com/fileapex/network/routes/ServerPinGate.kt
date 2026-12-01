package com.fileapex.network.routes

import com.fileapex.di.FileApexServices
import com.fileapex.network.FileApexServer
import com.fileapex.network.PeerPinGate
import com.fileapex.util.TimeUtils
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond

/** The paired device that proved who it is, else the TLS peer's address; the spliced loopback address would put every peer in one bucket. */
internal suspend fun FileApexServer.pinKey(call: ApplicationCall): String =
    authenticatedPeerId(call)
        ?: bridgedPeer(call)?.let { peer -> peer.deviceId.ifBlank { peer.remoteIp } }
        ?: call.request.local.remoteAddress.trim()

/**
 * Answers 403 pin_required, or 429 slow_down for a peer locked out after repeated wrong PINs (when the owner turned the
 * lockout on), and returns true when the request must not go ahead. With PIN required off it never refuses.
 */
internal suspend fun FileApexServer.denyPin(call: ApplicationCall, provided: String = providedPin(call)): Boolean {
    val settings = FileApexServices.settings
    val verdict = pinGate.check(
        required = settings.pinRequiredEnabled.value,
        lockoutEnabled = settings.pinLockoutEnabled.value,
        expected = settings.devicePin.value,
        provided = provided,
        peerKey = pinKey(call),
        nowMs = TimeUtils.now()
    )
    when (verdict) {
        PeerPinGate.Verdict.Accepted -> return false
        PeerPinGate.Verdict.Required -> call.respond(HttpStatusCode.Forbidden, "pin_required")
        PeerPinGate.Verdict.Locked -> call.respond(HttpStatusCode.TooManyRequests, "slow_down")
    }
    return true
}
