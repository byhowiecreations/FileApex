@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FATlsConnection
import com.fileapex.network.loopback.LoopbackConnection
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.security.tls.PeerTlsRoute
import com.fileapex.security.tls.PeerTlsRoutes
import com.fileapex.security.tls.PeerTlsStatus
import com.fileapex.security.tls.TlsPinFormat
import com.fileapex.security.tls.receiveInto
import com.fileapex.security.tls.sendBytes
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.IOException

/** One blocking connection to a peer, plain or pinned TLS. Closing it from another thread ends a blocked read. */
internal interface PeerStream : AutoCloseable {
    /** Bytes read into [buffer], -1 at the end of the stream; a silent peer fails with an IOException. */
    fun read(buffer: ByteArray): Int

    fun write(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset)
}

private class PlainPeerStream(private val connection: LoopbackConnection) : PeerStream {
    override fun read(buffer: ByteArray): Int = connection.read(buffer)

    override fun write(bytes: ByteArray, offset: Int, length: Int) =
        connection.write(if (offset == 0 && length == bytes.size) bytes else bytes.copyOfRange(offset, offset + length))

    override fun close() = connection.close()
}

private class TlsPeerStream(private val connection: FATlsConnection, private val readTimeoutMs: Int) : PeerStream {
    override fun read(buffer: ByteArray): Int {
        val count = connection.receiveInto(buffer, readTimeoutMs)
        if (count < 0) throw IOException("TLS read failed: ${connection.failure}")
        return if (count == 0) -1 else count
    }

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (!connection.sendBytes(bytes, offset, length)) throw IOException("TLS write failed: ${connection.failure}")
    }

    override fun close() = connection.close()
}

/**
 * Connects to a peer over pinned mutual TLS when [PeerTlsRoutes] has a route for it and over plain TCP otherwise. A pinned
 * peer is never reached over HTTP: failures surface as exceptions. A key other than the pinned one is reported to
 * [PeerTlsStatus] so the user can settle it.
 */
internal fun openPeerStream(host: String, port: Int, connectTimeoutMs: Int, readTimeoutMs: Int): PeerStream {
    val route = PeerTlsRoutes.lookup(host, port) ?: return PlainPeerStream(com.fileapex.network.loopback.connectTcp(host, port, connectTimeoutMs, readTimeoutMs))
    if (route.preamble.isNotEmpty()) throw IOException("Tailnet routes are not available on this platform")
    return connectPinned(host, route, connectTimeoutMs, readTimeoutMs)
}

private fun connectPinned(host: String, route: PeerTlsRoute, connectTimeoutMs: Int, readTimeoutMs: Int): PeerStream {
    var observedPin = ""
    val connection = FATlsConnection(host, route.tlsPort, AppleTlsIdentityStore.getOrCreate()) { spki ->
        val pin = TlsPinFormat.ofSpki(spki!!.toByteArray())
        val accepted = route.pins.any { TlsPinFormat.matches(it, pin) }
        if (!accepted) observedPin = pin
        accepted
    }
    if (!connection.connectWithTimeoutMs(connectTimeoutMs)) {
        connection.close()
        if (observedPin.isNotEmpty()) {
            PeerTlsStatus.keyChangeObserved(route.deviceId, observedPin, route.tlsPort)
            println("PeerTls: pin mismatch for ${route.deviceId}, expected ${route.pins.joinToString { TlsPinFormat.forLog(it) }}")
            throw IOException("The peer's key does not match the pinned key")
        }
        throw IOException("TLS connect failed: ${connection.failure}")
    }
    return TlsPeerStream(connection, readTimeoutMs)
}

internal fun openTlsStream(connection: FATlsConnection, readTimeoutMs: Int): PeerStream = TlsPeerStream(connection, readTimeoutMs)
