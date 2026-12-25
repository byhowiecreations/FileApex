package com.fileapex.domain.pairing

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.peer.PeerNodeStateMapper
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.localDeviceHardwareProfile
import com.fileapex.security.tls.ClassicalKeyExchange
import com.fileapex.session.DeviceSessionManager
import com.fileapex.util.NetworkUtils
import com.fileapex.util.cancellableCatching

/** The device this one just paired with and the roster it had before, for the cluster sync that follows. */
class JoinedHost(val peer: PairedDeviceEntity, val preexistingIds: Set<String>, val host: String, val port: Int)

/** The joining side of a pairing, shared by the window and the command line: the handshake, then adopting the host and its pin. */
object OutboundPairing {
    private val repository get() = FileApexServices.deviceRepository
    private val identity: LocalIdentity get() = FileApexServices.localIdentity

    suspend fun complete(payload: PairingPayload, pin: String?): JoinedHost {
        // Snapshot before anything is adopted: only this pre-pairing cluster is ours to announce.
        val preexistingIds = repository.listDevices().map { it.deviceId }.toSet()
        val broadcasterId = payload.deviceId
        val broadcasterName = payload.deviceName
        val broadcasterRoot = payload.rootPath

        // The pairing code that was scanned, typed or auto-filled is the authorization; there is no second check.
        val hostPort = payload.tlsPort

        val broadcasterEntity = ClassicalKeyExchange.pairingHost(PairedDeviceEntity(
            deviceId = broadcasterId,
            deviceName = broadcasterName,
            lastKnownIp = payload.host,
            port = payload.port,
            publicKeyHash = payload.publicKeyHash,
            rootPath = broadcasterRoot
        ), saidIt = payload.classicalKeyExchange)

        val scannerHost = NetworkUtils.preferredLanIpv4()
        if (!NetworkUtils.isUsableLanIpv4(scannerHost)) {
            error(AppI18n.t("no_lan_ipv4_reverse"))
        }
        val scannerEntity = ClassicalKeyExchange.describe(PairedDeviceEntity(
            deviceId = identity.deviceId,
            deviceName = identity.deviceName,
            lastKnownIp = scannerHost,
            port = identity.sharePort,
            publicKeyHash = "",
            rootPath = identity.rootPath,
            tlsPin = com.fileapex.security.tls.LocalTlsInfo.pin,
            tlsPort = com.fileapex.security.tls.LocalTlsInfo.port
        ), os = localDeviceHardwareProfile().os, protocols = PeerNodeStateMapper.ownProtocols())
        FileApexServices.pairingCoordinator.awaitShareServerReady()

        // One way to pair: TLS to the host, then either the scanned QR secret or the number both users compare.
        if (hostPort <= 0) {
            println("OutboundPairing: ${broadcasterName} offers no TLS port, so it cannot pair securely")
            error(AppI18n.t("pairing_handshake_failed", "unsupported"))
        }
        val exchange = com.fileapex.network.SecurePairingExchange(
            host = payload.host,
            tlsPort = hostPort,
            hostDeviceId = broadcasterId,
            scanner = scannerEntity,
            devicePin = pin.orEmpty().trim(),
            timeoutMs = 120_000L,
            qrHostPin = if (payload.tlsPinTrusted) payload.tlsPin else "",
            qrSecret = payload.pairingSecret,
            classicalHost = payload.classicalKeyExchange
        )
        val outcome = if (payload.pairingSecret.isNotBlank()) {
            com.fileapex.network.securePairingQrExchange(exchange)
        } else {
            com.fileapex.network.securePairingSasExchange(exchange) { code ->
                com.fileapex.domain.pairing.PairingConfirmations.board.askJoiner(
                    com.fileapex.domain.pairing.JoinerCheck(hostName = broadcasterName, checkCode = code),
                    com.fileapex.domain.pairing.PairingConfirmations.JOINER_CONFIRM_TIMEOUT_MS
                )
            }
        }
        val provenPin = when (outcome) {
            is com.fileapex.network.SecurePairingOutcome.Paired -> outcome.hostPin
            com.fileapex.network.SecurePairingOutcome.Declined -> error(AppI18n.t("pairing_cancelled"))
            is com.fileapex.network.SecurePairingOutcome.Rejected -> error(securePairingMessage(outcome.code))
            is com.fileapex.network.SecurePairingOutcome.Unreachable -> {
                println("OutboundPairing: secure pairing unreachable - ${outcome.reason}")
                error(com.fileapex.network.PeerLanHttpPolicy.unreachableMessage(payload.host, payload.port))
            }
            is com.fileapex.network.SecurePairingOutcome.NotVerified -> {
                println("OutboundPairing: secure pairing not verified - ${outcome.reason}")
                error(AppI18n.t("pairing_handshake_failed", "verification"))
            }
        }
        // Stored only now, with the key the handshake proved.
        repository.adoptFromPairing(broadcasterEntity)
        repository.recordTlsPin(broadcasterId, provenPin, hostPort, rejoin = true)
        if (!pin.isNullOrBlank()) {
            FileApexServices.client.rememberSessionPin(payload.host, payload.port, pin)
            DeviceSessionManager.markDeviceAccessed(broadcasterId)
        }

        // Only now, after the handshake, is this device a pinned peer of the host: its identity is read once, introductions
        // can only be sealed for a peer whose key we hold.
        cancellableCatching("DevicesPairingActions completePairing") { FileApexServices.client.fetchPeerNodeState(payload.host, payload.port) }
            .getOrNull()
            ?.let { state ->
                repository.applyPeerNodeState(state, rosterDeviceId = payload.deviceId, observedDirectly = true)
            }
        return JoinedHost(broadcasterEntity, preexistingIds, payload.host, payload.port)
    }

    /** Cluster sync after a pairing; it can take seconds on a cold LAN, so callers run it after they reported success. */
    suspend fun settle(joined: JoinedHost) {
        val broadcasterId = joined.peer.deviceId
        cancellableCatching {
            if (!FileApexServices.pairingCoordinator.awaitPairingReady(broadcasterId, TLS_CONFIRM_WAIT_MS)) {
                println("OutboundPairing: pairing with $broadcasterId not ready; cluster sync left to catch-up")
                return@cancellableCatching
            }
            FileApexServices.membershipHub?.onJoinedHost(broadcasterId, com.fileapex.security.tls.LocalTlsInfo.pin)
            FileApexServices.pairingCoordinator.afterOutboundPair(joined.peer, preexistingDeviceIds = joined.preexistingIds)
        }.onFailure { error ->
            println("OutboundPairing: post-pair cluster sync failed - ${error.message}")
        }
    }
}

private fun securePairingMessage(code: String): String = when {
    "pin_required" in code -> AppI18n.t("incorrect_pin_pairing")
    "pairing_declined" in code -> AppI18n.t("pairing_declined")
    "pairing_busy" in code -> AppI18n.t("pairing_busy")
    "slow_down" in code -> AppI18n.t("pairing_slow_down")
    "pairing_update_joiner" in code -> AppI18n.t("pairing_update_this_device")
    "pairing_update_host" in code -> AppI18n.t("pairing_update_other_device")
    "pairing_code" in code -> AppI18n.t("pairing_code_expired")
    else -> AppI18n.t("pairing_handshake_failed", code)
}

internal const val TLS_CONFIRM_WAIT_MS = 10L * 60L * 1000L
