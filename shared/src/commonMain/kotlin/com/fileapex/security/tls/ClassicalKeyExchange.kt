package com.fileapex.security.tls

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.domain.peer.PeerNodeProtocols
import com.fileapex.domain.peer.PeerNodeStateMapper
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.platform.localDeviceHardwareProfile

/**
 * The one exception to post-quantum TLS: Apple's TLS has no hybrid group below version 26, so an iPhone or iPad on such
 * a system says so in its protocol list and may use X25519 alone. A device that never said it is held to the hybrids.
 */
object ClassicalKeyExchange {
    const val MARKER = "fileapex.v1.tls.classical"

    fun advertised(postQuantum: Boolean = postQuantumTls(), os: String = localDeviceHardwareProfile().os): List<String> =
        if (!postQuantum && PeerPlatform.isIphoneOrIpad(os)) listOf(MARKER) else emptyList()

    /** X25519 is added behind the hybrids when calling such a device. The other end picks, and TLS 1.3 proves the offer reached it unchanged, so a false claim weakens nothing. */
    fun offeredTo(device: PairedDeviceEntity): Boolean = MARKER in PeerNodeStateMapper.decodeProtocols(device.supportedProtocolsJson)

    fun acceptedFrom(device: PairedDeviceEntity): Boolean = PeerPlatform.isIphoneOrIpad(device.os, device.platform) && offeredTo(device)

    /** [device] as its own pairing request carries it: the host needs both facts before this device's next connection. */
    fun describe(device: PairedDeviceEntity, os: String, protocols: List<String>): PairedDeviceEntity =
        device.copy(os = os, supportedProtocolsJson = PeerNodeStateMapper.encodeProtocols(protocols))

    /** The host this device pairs with in person. It hides its system from a stranger, so one that said it is taken for what alone says so; its own profile replaces this later. */
    fun pairingHost(host: PairedDeviceEntity, saidIt: Boolean): PairedDeviceEntity =
        if (saidIt) describe(host, os = "ios", protocols = PeerNodeProtocols.DEFAULT + MARKER) else host
}
