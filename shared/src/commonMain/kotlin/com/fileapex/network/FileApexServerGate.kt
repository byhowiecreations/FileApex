package com.fileapex.network

import com.fileapex.di.FileApexServices
import com.fileapex.network.routes.rejectBridgedRequest
import com.fileapex.security.tls.TlsTransportPolicy
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import kotlinx.coroutines.CancellationException

/**
 * The gate every request passes before routing: revoked and bridged peers, plain HTTP from a pinned peer, default deny for
 * peer routes, the unauthenticated and web intake throttles and the revocation check. Returns true when the call has
 * already been answered, so routing must not run.
 */
internal suspend fun FileApexServer.gateCall(call: ApplicationCall): Boolean {
    val path = call.request.local.uri
    val bridged = bridgedPeer(call)
    if (bridged?.revokedOnly == true && !RevokedAccess.allows(call.request.local.method.value, path)) {
        answerRevoked(call, bridged.deviceId, identityProvider().deviceId)
        return true
    }
    if (isBridgeConnection(call) && rejectBridgedRequest(call, bridged, path)) {
        return true
    }
    if (bridged == null && !isBridgeConnection(call) && TlsTransportPolicy.requiresTls(path)) {
        val claimed = requesterDeviceId(call)
        val claimedDevice = claimed.takeIf { it.isNotEmpty() }
            ?.let { com.fileapex.util.cancellableCatching("FileApexServer: FileApexServices.deviceRepository.getDevice") { FileApexServices.deviceRepository.getDevice(it) }.getOrNull() }
        if (claimedDevice != null && !claimedDevice.isRemoved && claimedDevice.tlsPin.isNotEmpty()) {
            onLog("Rejected plain HTTP from pinned peer $claimed for ${path.substringBefore('?')} from ${com.fileapex.util.NetworkUtils.lastOctetLabel(call.request.local.remoteAddress.trim())}", null)
            call.respond(HttpStatusCode.Forbidden, "tls_required")
            return true
        }
    }
    // Default deny: apart from the few open routes (RouteAuthPolicy), a caller has to be a paired device
    // that proved who it is. `from` is only a claim; the identity comes from the pinned TLS certificate
    // (the TLS front, which the LAN and the tailnet both reach) or the Iroh bridge.
    val remoteSource = call.request.local.remoteAddress.trim()
    if (RouteAuthPolicy.accessFor(path) == RouteAccess.Peer) {
        val authenticatedId = authenticatedPeerId(call)
        if (authenticatedId != null && PeerVersionGate.requiresUpdate(peerAppVersion(authenticatedId))) {
            call.respond(HttpStatusCode.UpgradeRequired, "peer_update_required")
            return true
        }
        if (authenticatedId == null && bridged?.revokedOnly != true) {
            val tooMany = unauthenticatedThrottle.hitAndCheck(remoteSource, com.fileapex.util.TimeUtils.now())
            if (!tooMany && rejectionLogged.putIfAbsent(remoteSource, true) == null) {
                onLog(
                    "Rejected unauthenticated ${call.request.local.method.value} ${path.substringBefore('?')} from " +
                        com.fileapex.util.NetworkUtils.lastOctetLabel(remoteSource),
                    null
                )
            }
            call.respond(
                if (tooMany) HttpStatusCode.TooManyRequests else HttpStatusCode.Unauthorized,
                "authentication_required"
            )
            return true
        }
    } else if (path.startsWith("/api/v1/web/") &&
        webIntakeThrottle.hitAndCheck(remoteSource, com.fileapex.util.TimeUtils.now())
    ) {
        call.respond(HttpStatusCode.TooManyRequests, "slow_down")
        return true
    }
    if (!path.startsWith("/api/v1/pairing") && !path.startsWith("/api/v2/pairing") && !path.startsWith("/api/v1/auth") &&
        RevokedAccess.gatedAsRevoked(call.request.local.method.value, path)
    ) {
        val from = bridged?.deviceId ?: call.request.queryParameters["from"]?.trim().orEmpty().ifEmpty {
            call.request.headers["X-FileApex-Device-Id"]?.trim().orEmpty()
        }
        val membershipVersion = call.request.queryParameters["mv"]?.toLongOrNull()
            ?: call.request.headers["X-FileApex-Membership-Version"]?.toLongOrNull()
            ?: 0L
        if (from.isNotEmpty()) {
            val isRevoked = try {
                isDeviceRevoked(from, membershipVersion)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Not a "revoked" answer: that tells the caller it was removed and can make it wipe itself.
                onLog("Revocation gate failed for $from", error)
                call.respond(HttpStatusCode.ServiceUnavailable, "revocation_check_failed")
                return true
            }
            if (isRevoked) {
                answerRevoked(call, from, identityProvider().deviceId)
                return true
            }
        }
    }
    recordPairLink(call)
    rememberInboundPeer(call)
    return false
}
