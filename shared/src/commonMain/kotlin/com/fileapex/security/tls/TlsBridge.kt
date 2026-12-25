package com.fileapex.security.tls

import kotlin.concurrent.Volatile
import com.fileapex.concurrent.ConcurrentHashMap

/** A peer authenticated by its pinned client certificate on the TLS front. */
data class BridgedPeer(
    val deviceId: String,
    val pin: String,
    val remoteIp: String,
    /** A client key nobody has paired yet, let in only while this device shows its pairing screen; reaches the secure pairing route alone. */
    val pairingOnly: Boolean = false,
    /** The key of a device this one removed: it completes the handshake only to be answered `401 revoked`, never anything else. */
    val revokedOnly: Boolean = false
)

/**
 * The TLS front forwards each connection to the loopback bridge port from a unique local source port.
 * The server maps that source port back to the authenticated peer. Nothing is read from request
 * headers, and a local process that connects to the bridge port directly has no entry here.
 */
object TlsBridgeRegistry {
    private val peers = ConcurrentHashMap<Int, BridgedPeer>()

    fun register(sourcePort: Int, peer: BridgedPeer) {
        peers[sourcePort] = peer
    }

    fun unregister(sourcePort: Int) {
        peers.remove(sourcePort)
    }

    fun lookup(sourcePort: Int): BridgedPeer? = peers[sourcePort]

    fun clear() = peers.clear()
}

interface TlsPeerDirectory {
    /** Device id whose stored pin (or pending alternate pin) equals [pin]; null for strangers. */
    fun deviceIdForPin(pin: String): String?

    /** Device id of a removed device whose pin is still kept, so it can be told it was removed; null otherwise. */
    fun revokedDeviceIdForPin(pin: String): String? = null

    /** True for a device that may connect without a post-quantum key exchange, see [ClassicalKeyExchange]. */
    fun usesClassicalKeyExchange(deviceId: String): Boolean = false

    /** False keeps the classical exchange out of every handshake. */
    val hasClassicalPeers: Boolean get() = false
}

interface TlsFront {
    /** Loopback port the HTTP server must also listen on. Decrypted traffic is forwarded there. */
    val bridgePort: Int

    /** Starts the TLS listener and returns the bound port, or throws. */
    fun start(): Int
    fun stop()
}

/** Platforms register a factory at startup; null result means no TLS (HTTP only). The bridge port is the one the HTTP server already bound. */
object TlsFrontProvider {
    @Volatile
    var factory: ((bindHost: String, bridgePort: Int) -> TlsFront?)? = null
}
