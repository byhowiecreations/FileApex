package com.fileapex.domain.peer

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import com.fileapex.data.db.PairedDeviceEntity

/**
 * Peer metadata payload for LAN identity broadcasts.
 *
 * [deviceId] is the immutable primary key. [deviceName] and network fields are mutable;
 * the latest payload for a given [deviceId] wins.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class PeerNodeState(
    val deviceId: String,
    val deviceName: String,
    val ipAddress: String = "",
    /** Legacy wire field, read only for backward compatibility; an empty value is not sent. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val lastKnownIp: String = "",
    val port: Int,
    val clientVersion: String = "",
    /** Legacy wire field, read only for backward compatibility; an empty value is not sent. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val appVersion: String = "",
    val clientVersionCode: Int = 0,
    /** Legacy wire field, read only for backward compatibility; zero is not sent. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val appVersionCode: Int = 0,
    val platform: String = "",
    /** OS slug: android, macos, windows, linux. */
    val os: String = "",
    val deviceMake: String = "",
    val deviceModel: String = "",
    val supportedProtocols: List<String> = PeerNodeProtocols.DEFAULT,
    val lastSeenTimestamp: Long = 0L,
    val rootPath: String = "/",
    val publicKeyHash: String = "",
    val publicKey: String = "",
    val pinRequired: Boolean = false,
    /** Legacy wall-clock version kept for builds before 0.14.3a; ignored when [membershipProtocol] is set. */
    val clusterVersion: Long = 0L,
    val isRemoved: Boolean = false,
    val removedAt: Long? = null,
    val membershipVersion: Long = 0L,
    val membershipProtocol: Int = 0,
    /** Claimed SPKI SHA-256 hex of this device's TLS key. Never trusted unless it matches a stored pin. */
    val tlsPin: String = "",
    val tlsPort: Int = 0,
    /** [com.fileapex.security.tls.TlsRotationProof] as JSON while this device recently replaced its TLS key. */
    val tlsRotation: String = "",
    /** Salted hash of this device's OS machine id. Sent to paired devices only; a stranger's reply leaves it blank. */
    val hardwareHash: String = ""
) {
    val resolvedClientVersion: String
        get() = clientVersion.trim().ifBlank { appVersion.trim() }

    val resolvedClientVersionCode: Int
        get() = clientVersionCode.takeIf { it > 0 } ?: appVersionCode

    val resolvedIpAddress: String
        get() = ipAddress.trim().ifBlank { lastKnownIp.trim() }

    /** Docker does not publish presence. Its clientVersion is the marker. */
    fun publishesPresence(): Boolean = publishesPresence(clientVersion)
}

/**
 * The one definition of a Docker node. The daemon reports this client version, and older apps depend on it, so it stays on
 * the wire; its real app version travels in `appVersion` and is stored on the roster row.
 */
object DockerNode {
    const val CLIENT_VERSION = "docker"

    fun isClientVersion(clientVersion: String?): Boolean = clientVersion.orEmpty().trim().equals(CLIENT_VERSION, ignoreCase = true)
}

/** Docker does not publish presence of its own. */
fun publishesPresence(clientVersion: String): Boolean = !DockerNode.isClientVersion(clientVersion)

/**
 * A roster never supplies presence for anyone: each device learns `lastSeen` only from its own
 * direct contact with that peer.
 */
fun rosterWithoutRelayedPresence(roster: List<PairedDeviceEntity>): List<PairedDeviceEntity> = roster.map { device ->
    if (device.lastSeenEpochMs == 0L) device else device.copy(lastSeenEpochMs = 0L)
}
