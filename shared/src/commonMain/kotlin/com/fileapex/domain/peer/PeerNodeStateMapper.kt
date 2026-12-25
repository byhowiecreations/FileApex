package com.fileapex.domain.peer

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.device.DeviceDisplayNames
import com.fileapex.data.identity.LocalDeviceNameStore
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.platform.defaultDownloadsDir
import com.fileapex.platform.localDeviceHardwareProfile
import com.fileapex.update.currentAppVersionCode
import com.fileapex.update.currentAppVersionName
import com.fileapex.util.NetworkUtils
import com.fileapex.util.TimeUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.fileapex.util.cancellableCatching

/**
 * Maps between Room storage and the atomic [PeerNodeState] wire model.
 */
object PeerNodeStateMapper {
    private val protocolsJson = Json { encodeDefaults = true }

    fun selfState(
        identity: LocalIdentity,
        membershipVersion: Long = 0L,
        deviceName: String = LocalDeviceNameStore.current().ifBlank { identity.deviceName },
        pinRequired: Boolean = false,
        lastSeenTimestamp: Long = TimeUtils.now()
    ): PeerNodeState {
        val advertiseIp = NetworkUtils.lanBindCandidates().firstOrNull()
            ?: NetworkUtils.preferredLanIpv4()
        val hardware = localDeviceHardwareProfile()
        val localPublicKey = com.fileapex.domain.clipboard.ClipboardE2ee.publicKeyBase64()
        return PeerNodeState(
            deviceId = identity.deviceId,
            deviceName = deviceName.trim(),
            ipAddress = advertiseIp,
            port = identity.sharePort,
            clientVersion = currentAppVersionName(),
            clientVersionCode = currentAppVersionCode(),
            platform = hardware.platform.ifBlank { currentPlatformLabel() },
            os = hardware.os,
            deviceMake = hardware.deviceMake,
            deviceModel = hardware.deviceModel,
            supportedProtocols = ownProtocols(),
            lastSeenTimestamp = lastSeenTimestamp,
            rootPath = identity.rootPath,
            publicKeyHash = com.fileapex.security.IdentityBinding.hashFor(identity.deviceId, localPublicKey),
            publicKey = localPublicKey,
            pinRequired = pinRequired,
            clusterVersion = lastSeenTimestamp.takeIf { it > 0L } ?: TimeUtils.now(),
            isRemoved = false,
            removedAt = null,
            membershipVersion = membershipVersion,
            membershipProtocol = 0,
            tlsPin = com.fileapex.security.tls.LocalTlsInfo.pin,
            tlsPort = com.fileapex.security.tls.LocalTlsInfo.port,
            tlsRotation = com.fileapex.security.tls.LocalTlsInfo.rotation,
            hardwareHash = com.fileapex.platform.HardwareId.local
        )
    }

    /** What an unauthenticated caller of `/identity` gets: reachability and pairing only. */
    fun forStranger(state: PeerNodeState): PeerNodeState = state.copy(
        ipAddress = "",
        lastKnownIp = "",
        platform = "",
        os = "",
        deviceMake = "",
        deviceModel = "",
        rootPath = "/",
        hardwareHash = ""
    )

    fun toEntity(state: PeerNodeState, existing: PairedDeviceEntity? = null): PairedDeviceEntity {
        val deviceId = state.deviceId.trim()
        require(deviceId.isNotEmpty()) { "PeerNodeState.deviceId cannot be empty" }
        val incomingMake = state.deviceMake.trim()
        val incomingModel = state.deviceModel.trim()
        val make = incomingMake.ifBlank { existing?.deviceMake.orEmpty() }
        val model = incomingModel.ifBlank { existing?.deviceModel.orEmpty() }
        val keptName = existing?.deviceName?.trim().orEmpty()
        val name = if (existing != null && incomingMake.isEmpty() && incomingModel.isEmpty() &&
            keptName.isNotEmpty() && !DeviceDisplayNames.isPlaceholder(keptName)
        ) {
            keptName
        } else {
            DeviceDisplayNames.merge(
                existingName = existing?.deviceName.orEmpty(),
                incomingName = state.deviceName,
                make = make,
                model = model
            )
        }
        val incomingVersion = state.clusterVersion
        val existingVersion = existing?.clusterVersion ?: 0L
        val version = if (incomingVersion > 0L) incomingVersion else existingVersion
        return PairedDeviceEntity(
            deviceId = deviceId,
            deviceName = name.ifBlank { com.fileapex.i18n.AppI18n.t("paired_device") },
            lastKnownIp = state.resolvedIpAddress.ifBlank { existing?.lastKnownIp.orEmpty() },
            port = state.port.takeIf { it > 0 } ?: existing?.port ?: 0,
            publicKeyHash = state.publicKeyHash.trim().ifBlank { existing?.publicKeyHash.orEmpty() },
            publicKey = state.publicKey.trim().ifBlank { existing?.publicKey.orEmpty() },
            e2eeEnabled = state.publicKey.trim().isNotEmpty() || existing?.e2eeEnabled == true,
            rootPath = run {
                val platformStr = state.platform.trim().ifBlank { existing?.platform.orEmpty() }
                val isAndroid = platformStr.trim().equals("android", ignoreCase = true)
                val defaultRoot = if (isAndroid) "/storage/emulated/0" else "/"
                state.rootPath.trim().takeIf { it.isNotEmpty() && it != "/" }
                    ?: existing?.rootPath?.trim()?.takeIf { it.isNotEmpty() && it != "/" }
                    ?: defaultRoot
            },
            clientVersion = state.resolvedClientVersion.ifBlank { existing?.clientVersion.orEmpty() },
            clientVersionCode = state.resolvedClientVersionCode.takeIf { it > 0 }
                ?: existing?.clientVersionCode
                ?: 0,
            platform = state.platform.trim().ifBlank { existing?.platform.orEmpty() },
            os = state.os.trim().ifBlank { existing?.os.orEmpty() },
            deviceMake = state.deviceMake.trim().ifBlank { existing?.deviceMake.orEmpty() },
            deviceModel = state.deviceModel.trim().ifBlank { existing?.deviceModel.orEmpty() },
            supportedProtocolsJson = encodeProtocols(
                state.supportedProtocols.ifEmpty { PeerNodeProtocols.DEFAULT }
            ),
            lastSeenEpochMs = maxOf(
                if (state.publishesPresence()) state.lastSeenTimestamp.coerceAtLeast(0L) else 0L,
                existing?.lastSeenEpochMs ?: 0L
            ),
            clusterVersion = version,
            isRemoved = state.isRemoved,
            removedAt = state.removedAt ?: if (state.isRemoved) version else null,
            tailnetHostname = existing?.tailnetHostname.orEmpty(),
            tailnetIpv4 = existing?.tailnetIpv4.orEmpty(),
            hardwareHash = state.hardwareHash.trim().ifBlank { existing?.hardwareHash.orEmpty() },
            appVersion = state.appVersion.trim().ifBlank { existing?.appVersion.orEmpty() }
        )
    }

    fun fromEntity(entity: PairedDeviceEntity): PeerNodeState {
        return PeerNodeState(
            deviceId = entity.deviceId,
            deviceName = entity.deviceName,
            ipAddress = entity.lastKnownIp,
            port = entity.port,
            clientVersion = entity.clientVersion,
            clientVersionCode = entity.clientVersionCode,
            platform = entity.platform,
            os = entity.os,
            deviceMake = entity.deviceMake,
            deviceModel = entity.deviceModel,
            supportedProtocols = decodeProtocols(entity.supportedProtocolsJson),
            lastSeenTimestamp = entity.lastSeenEpochMs,
            rootPath = entity.rootPath,
            publicKeyHash = entity.publicKeyHash,
            publicKey = entity.publicKey,
            clusterVersion = entity.clusterVersion,
            isRemoved = entity.isRemoved,
            removedAt = entity.removedAt,
            membershipVersion = entity.clusterVersion,
            membershipProtocol = 0,
            tlsPin = entity.tlsPin,
            tlsPort = entity.tlsPort
        )
    }

    fun ownProtocols(): List<String> =
        com.fileapex.iroh.IrohRuntime.advertisedProtocols() + com.fileapex.security.tls.ClassicalKeyExchange.advertised()

    fun encodeProtocols(protocols: List<String>): String =
        protocolsJson.encodeToString(protocols.distinct())

    fun decodeProtocols(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return PeerNodeProtocols.DEFAULT
        return cancellableCatching("PeerNodeStateMapper: step") { protocolsJson.decodeFromString<List<String>>(trimmed) }
            .getOrDefault(PeerNodeProtocols.DEFAULT)
    }
}
