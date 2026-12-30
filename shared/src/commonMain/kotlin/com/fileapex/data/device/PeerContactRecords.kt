package com.fileapex.data.device

import com.fileapex.data.db.getAllDevicesIncludingTombstones
import com.fileapex.data.db.DeviceDao
import com.fileapex.data.db.isDockerNode
import com.fileapex.i18n.AppI18n
import com.fileapex.util.TimeUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Small updates to a peer's row that follow from contact with it: last seen, address, tailnet address,
 * TLS pin, bound key and name. The one thing they change in another row is an address it no longer has ([PeerEndpointRules]).
 */
internal class PeerContactRecords(
    private val deviceDao: DeviceDao,
    private val mutex: Mutex,
    private val pins: TlsPinStore
) {
    /**
     * Records a successful health probe when the full identity payload could not be fetched.
     * Preserves version metadata while extending the offline grace window.
     */
    suspend fun touchPeerLastSeen(
        deviceId: String,
        ip: String,
        port: Int,
        epochMs: Long = TimeUtils.now(),
        proven: Boolean = false
    ): Boolean = mutex.withLock {
        val trimmedId = deviceId.trim()
        if (trimmedId.isEmpty()) return false
        val existing = deviceDao.getDevice(trimmedId) ?: return false
        if (existing.isRemoved) return false
        val cleanedIp = ip.trim()
        val nextEpoch = epochMs.coerceAtLeast(existing.lastSeenEpochMs)
        if (PeerEndpointRules.isLoopbackOrUnspecified(cleanedIp)) {
            // The peer answered through a loopback bridge: it was seen, but that is not its address.
            deviceDao.touchLastSeenEpoch(trimmedId, nextEpoch)
            return true
        }
        if (proven) PeerEndpointRules.takeFromOthers(deviceDao, trimmedId, cleanedIp, port)
        if (existing.lastSeenEpochMs == nextEpoch &&
            existing.lastKnownIp == cleanedIp &&
            existing.port == port
        ) {
            return false
        }
        deviceDao.touchLastSeen(trimmedId, cleanedIp, port, nextEpoch)
        true
    }

    /**
     * A profile that came with the chain: names, address, ports and keys of a device this device already holds as an
     * active member. Only profile columns are written; a profile never supplies presence, never evicts a usable
     * address with one from another subnet, and never touches membership. A relayed copy may be days old, so it gives an
     * address and ports only to a device that has none here. [ownProfile] is true when the device sent it
     * about itself; a relayed copy may fill a placeholder name but never replaces a name already held, or a stale name
     * spread by one member would undo a rename on every device.
     */
    suspend fun applyChainProfile(state: com.fileapex.domain.peer.PeerNodeState, ownProfile: Boolean): Boolean {
        val id = state.deviceId.trim()
        if (id.isEmpty()) return false
        var endpointTaken = false
        val changed = mutex.withLock {
            val existing = deviceDao.getDevice(id)?.takeUnless { it.isRemoved } ?: return@withLock null
            val mapped = com.fileapex.domain.peer.PeerNodeStateMapper.toEntity(state, existing)
            // A device owns its name: what it says about itself is taken as it is, even its hardware name over an older label.
            val own = state.deviceName.trim().takeIf { it.isNotEmpty() && !DeviceDisplayNames.isPlaceholder(it) }
            val incoming = when {
                ownProfile -> if (own != null) mapped.copy(deviceName = own) else mapped
                DeviceDisplayNames.isPlaceholder(existing.deviceName) -> mapped
                else -> mapped.copy(deviceName = existing.deviceName)
            }
            val held = RosterMerge.hasUsableEndpoint(existing)
            endpointTaken = !held || ownProfile
            val keepEndpoint = held && (!ownProfile || incoming.lastKnownIp != existing.lastKnownIp &&
                !com.fileapex.util.NetworkUtils.sameIpv4Slash24(incoming.lastKnownIp, existing.lastKnownIp))
            val addressTaken = !ownProfile && PeerEndpointRules.heldByAnother(deviceDao, id, incoming.lastKnownIp, incoming.port)
            val next = RosterMerge.normalize(
                incoming.copy(
                    lastSeenEpochMs = existing.lastSeenEpochMs,
                    lastKnownIp = if (keepEndpoint || addressTaken) existing.lastKnownIp else incoming.lastKnownIp,
                    port = if (keepEndpoint) existing.port else incoming.port,
                    clusterVersion = existing.clusterVersion,
                    supportedProtocolsJson = RosterMerge.knownProtocols(incoming.supportedProtocolsJson, existing.supportedProtocolsJson)
                ),
                existing
            )
            if (next.copy(isRemoved = existing.isRemoved, removedAt = existing.removedAt, tlsPin = existing.tlsPin, tlsPinAlt = existing.tlsPinAlt, tlsPort = existing.tlsPort) != existing) {
                deviceDao.upsertProfile(next)
            }
            if (ownProfile) PeerEndpointRules.takeFromOthers(deviceDao, id, next.lastKnownIp, next.port)
            true
        } ?: return false
        if (endpointTaken && state.tlsPort in 1..65535) pins.recordPort(id, state.tlsPort)
        return changed
    }

    /** Extends the online window without replacing the LAN address. Used for tailnet probes. */
    suspend fun touchPeerLastSeenEpoch(
        deviceId: String,
        epochMs: Long = TimeUtils.now()
    ): Boolean = mutex.withLock {
        val trimmedId = deviceId.trim()
        if (trimmedId.isEmpty()) return false
        val existing = deviceDao.getDevice(trimmedId) ?: return false
        if (existing.isRemoved) return false
        val nextEpoch = epochMs.coerceAtLeast(existing.lastSeenEpochMs)
        if (existing.lastSeenEpochMs == nextEpoch) return false
        deviceDao.touchLastSeenEpoch(trimmedId, nextEpoch)
        true
    }

    /** Stores a tailnet address only after /api/v1/identity matched [deviceId]. */
    suspend fun recordVerifiedTailnet(
        deviceId: String,
        hostname: String,
        ipv4: String
    ): Boolean = mutex.withLock {
        val trimmedId = deviceId.trim()
        val host = hostname.trim()
        val ip = ipv4.trim()
        if (trimmedId.isEmpty() || host.isEmpty() || !com.fileapex.tailscale.isTailscaleIPv4(ip)) {
            return false
        }
        val existing = deviceDao.getDevice(trimmedId) ?: return false
        if (existing.isRemoved) return false
        if (existing.tailnetHostname == host && existing.tailnetIpv4 == ip) return false
        deviceDao.updateTailnet(trimmedId, host, ip)
        true
    }

    /**
     * Hands the TLS pin for [deviceId] to the pin store. Only callers that received the pin over a trusted channel
     * (pairing QR, authenticated migration message, confirmed fingerprint) may use this. No merge path
     * ever copies a pin from incoming data.
     */
    suspend fun recordTlsPin(deviceId: String, pin: String, port: Int, alt: String = "", rejoin: Boolean = false, userConfirmed: Boolean = false): Boolean =
        mutex.withLock {
            val trimmedId = deviceId.trim()
            if (trimmedId.isEmpty()) return false
            val existing = deviceDao.getDevice(trimmedId) ?: return false
            if (existing.isRemoved && !rejoin) return false
            pins.record(trimmedId, pin, port, alt, rejoin, userConfirmed)
        }

    /**
     * A key-derived id takes only the key it is derived from. A legacy id is not derived from its key, so its key is taken
     * only when it arrived over a pinned TLS channel to a peer whose pin is already stored. A stored key is never replaced.
     */
    suspend fun recordPinnedPublicKey(deviceId: String, publicKey: String, viaPinnedTls: Boolean): Boolean =
        mutex.withLock {
            val trimmedId = deviceId.trim()
            val key = publicKey.trim()
            if (trimmedId.isEmpty() || !com.fileapex.security.IdentityBinding.isWellFormedKey(key)) return false
            val existing = deviceDao.getDevice(trimmedId) ?: return false
            if (existing.isRemoved || existing.publicKey.isNotBlank()) return false
            val derived = com.fileapex.security.IdentityBinding.isDerived(trimmedId)
            if (derived) {
                if (!com.fileapex.security.IdentityBinding.matches(trimmedId, key)) return false
            } else if (!viaPinnedTls || pins.entries().none { it.deviceId == trimmedId && !it.revoked }) {
                return false
            }
            deviceDao.upsertDevice(
                existing.copy(
                    publicKey = key,
                    publicKeyHash = if (derived) existing.publicKeyHash.ifBlank { com.fileapex.security.IdentityBinding.keyHash(key) } else existing.publicKeyHash
                )
            )
            true
        }

    suspend fun clearTailnet(deviceId: String): Boolean = mutex.withLock {
        val trimmedId = deviceId.trim()
        if (trimmedId.isEmpty()) return false
        val existing = deviceDao.getDevice(trimmedId) ?: return false
        if (existing.tailnetHostname.isEmpty() && existing.tailnetIpv4.isEmpty()) return false
        deviceDao.updateTailnet(trimmedId, "", "")
        true
    }

    /**
     * Takes the version a peer reported about itself (a Device Details snapshot) as the row's version. A Docker node keeps
     * "docker" as its client version, so its real version goes in `appVersion`. False when nothing changed or the device is not on the roster.
     */
    suspend fun recordPeerVersion(deviceId: String, versionName: String, versionCode: Int): Boolean = mutex.withLock {
        val id = deviceId.trim()
        val version = versionName.trim()
        if (id.isEmpty() || version.isEmpty()) return false
        val existing = deviceDao.getDevice(id)?.takeUnless { it.isRemoved } ?: return false
        if (existing.isDockerNode()) {
            if (existing.appVersion == version) return false
            deviceDao.upsertProfile(existing.copy(appVersion = version))
        } else {
            val code = versionCode.takeIf { it > 0 } ?: existing.clientVersionCode
            if (existing.clientVersion == version && existing.clientVersionCode == code) return false
            deviceDao.upsertProfile(existing.copy(clientVersion = version, clientVersionCode = code))
        }
        true
    }

    suspend fun rename(deviceId: String, newName: String) {
        mutex.withLock {
            val trimmed = newName.trim()
            require(trimmed.isNotEmpty()) { AppI18n.t("device_name_empty") }
            val existing = deviceDao.getDevice(deviceId) ?: return
            if (existing.deviceName == trimmed) return
            deviceDao.renameDevice(deviceId, trimmed)
        }
    }

    suspend fun updateEndpoint(deviceId: String, ip: String, port: Int) {
        mutex.withLock {
            val cleanedIp = ip.trim()
            if (PeerEndpointRules.isLoopbackOrUnspecified(cleanedIp)) return
            val existing = deviceDao.getDevice(deviceId) ?: return
            if (existing.lastKnownIp == cleanedIp && existing.port == port) return
            deviceDao.updateEndpoint(deviceId, cleanedIp, port)
        }
    }

    /** Repairs rows that stored a loopback bridge endpoint as the peer's address. Returns how many were fixed. */
    suspend fun clearLoopbackEndpoints(): Int = mutex.withLock {
        val broken = deviceDao.getAllDevicesIncludingTombstones()
            .filter { PeerEndpointRules.isLoopbackOrUnspecified(it.lastKnownIp) }
        broken.forEach { deviceDao.updateEndpoint(it.deviceId, "", it.port) }
        broken.size
    }

    private companion object {
        val TLS_PIN_FORMAT = Regex("[0-9a-f]{64}")
    }
}
