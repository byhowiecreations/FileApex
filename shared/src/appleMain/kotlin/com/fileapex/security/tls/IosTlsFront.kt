@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security.tls

import com.fileapex.util.copyOfLive
import com.fileapex.applecrypto.FATlsConnection
import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.applecrypto.FATlsListener
import com.fileapex.concurrent.AtomicBoolean
import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.concurrent.boundedDispatcher
import com.fileapex.network.loopback.LoopbackConnection
import com.fileapex.network.loopback.connectLoopback
import com.fileapex.security.crypto.toByteArray
import com.fileapex.util.monotonicNanos
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.io.IOException

private const val MAX_CONNECTIONS = 16
private const val BUFFER_BYTES = 64 * 1024
private const val ACCEPT_SLICE_MS = 500
private const val IDLE_TIMEOUT_MS = 5 * 60_000L
private const val SWEEP_INTERVAL_MS = 30_000L
private const val BACKLOG = 16
private const val BRIDGE_CONNECT_MS = 2_000

/**
 * TLS listener in front of the Ktor CIO server, which cannot terminate TLS. Each connection is authenticated by the
 * pin of its client key, registered in [TlsBridgeRegistry] under its loopback source port, and piped to [bridgePort]
 * with bounded buffers. The same rules as the JVM front: a stranger never completes the handshake, a key nobody has
 * paired is let in only while pairing is open and then reaches the pairing route alone, a removed device is let in
 * only to be told so.
 */
internal class IosTlsFront(
    private val identity: FATlsIdentity,
    private val directory: TlsPeerDirectory,
    private val preferredPort: Int,
    override val bridgePort: Int,
    private val allowUnpinned: () -> Boolean,
    private val idleTimeoutMs: Long = IDLE_TIMEOUT_MS,
    private val log: (String, Throwable?) -> Unit
) : TlsFront {
    private class Session(val tls: FATlsConnection, val upstream: LoopbackConnection, val peer: BridgedPeer) {
        @kotlin.concurrent.Volatile
        var lastActivity: Long = monotonicNanos()
        val closed = AtomicBoolean(false)

        fun close() {
            if (closed.compareAndSet(false, true)) {
                tls.close()
                upstream.close()
            }
        }
    }

    private val running = AtomicBoolean(false)
    private val sessions = ConcurrentHashMap<Int, Session>()
    private var listener: FATlsListener? = null
    private var scope: CoroutineScope? = null

    private fun standingOf(spki: ByteArray): PeerStanding {
        val pin = TlsPinFormat.ofSpki(spki)
        return PeerStanding.of(directory.deviceIdForPin(pin), directory.revokedDeviceIdForPin(pin), allowUnpinned())
    }

    override fun start(): Int {
        check(running.compareAndSet(false, true)) { "TLS front already started" }
        val check: (platform.Foundation.NSData?) -> Boolean = { spki -> spki != null && standingOf(spki.toByteArray()) != PeerStanding.Rejected }
        var started = FATlsListener(identity, preferredPort, check)
        if (!started.start()) {
            log("TLS port $preferredPort unavailable, using an ephemeral port", null)
            started = FATlsListener(identity, 0, check)
            if (!started.start()) {
                running.set(false)
                throw IOException("TLS listener failed: ${started.failure}")
            }
        }
        listener = started
        val dispatcher = boundedDispatcher("tls-front", MAX_CONNECTIONS * 2 + 4, 3)
        val frontScope = CoroutineScope(SupervisorJob() + dispatcher)
        scope = frontScope
        frontScope.launch { acceptLoop(started, frontScope) }
        frontScope.launch { sweepIdle() }
        log("TLS front listening on port ${started.port}, bridge $bridgePort", null)
        return started.port
    }

    override fun stop() {
        if (!running.compareAndSet(true, false)) return
        listener?.close()
        listener = null
        sessions.values.copyOfLive().forEach { it.close() }
        sessions.clear()
        scope?.cancel()
        scope = null
        log("TLS front stopped", null)
    }

    internal fun activePeers(): List<BridgedPeer> = sessions.values.map { it.peer }

    /** Closes connections whose device or pin is no longer in the directory (unpaired, re-keyed). */
    fun revalidate() {
        for (session in sessions.values.copyOfLive()) {
            val peer = session.peer
            val current = if (peer.revokedOnly) directory.revokedDeviceIdForPin(peer.pin) else directory.deviceIdForPin(peer.pin)
            if (!peer.pairingOnly && current != peer.deviceId) {
                log("TLS connection dropped: peer ${peer.deviceId} no longer pinned", null)
                session.close()
            }
        }
    }

    private fun acceptLoop(active: FATlsListener, frontScope: CoroutineScope) {
        while (running.get()) {
            val accepted = active.acceptWithTimeoutMs(ACCEPT_SLICE_MS) ?: continue
            if (sessions.size >= MAX_CONNECTIONS) {
                accepted.close()
                continue
            }
            frontScope.launch { handle(accepted, frontScope) }
        }
    }

    private suspend fun handle(tls: FATlsConnection, frontScope: CoroutineScope) {
        var session: Session? = null
        var sourcePort = -1
        try {
            val spki = tls.peerSpki?.toByteArray() ?: return
            val pin = TlsPinFormat.ofSpki(spki)
            val standing = PeerStanding.of(directory.deviceIdForPin(pin), directory.revokedDeviceIdForPin(pin), allowUnpinned())
            if (standing == PeerStanding.Rejected) {
                log("TLS client key ${TlsPinFormat.forLog(pin)} is not pinned", null)
                return
            }
            val deviceId = when (standing) {
                is PeerStanding.Paired -> standing.deviceId
                is PeerStanding.Revoked -> standing.deviceId
                else -> ""
            }
            val upstream = connectLoopback(bridgePort, BRIDGE_CONNECT_MS)
            sourcePort = upstream.localPort
            val peer = BridgedPeer(
                deviceId, pin, tls.remoteHost,
                pairingOnly = standing == PeerStanding.PairingOnly,
                revokedOnly = standing is PeerStanding.Revoked
            )
            val current = Session(tls, upstream, peer).also { session = it }
            TlsBridgeRegistry.register(sourcePort, peer)
            sessions[sourcePort] = current
            val toServer = frontScope.launch { pipeTlsToLoopback(current) }
            pipeLoopbackToTls(current)
            toServer.cancelPipe(current)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (running.get()) log("TLS connection ended: ${e::class.simpleName}", null)
        } finally {
            if (sourcePort > 0) {
                TlsBridgeRegistry.unregister(sourcePort)
                sessions.remove(sourcePort)
            }
            session?.close() ?: tls.close()
        }
    }

    private fun Job.cancelPipe(session: Session) {
        session.close()
        cancel()
    }

    private fun pipeTlsToLoopback(session: Session) {
        val buffer = ByteArray(BUFFER_BYTES)
        try {
            while (true) {
                val read = session.tls.receiveInto(buffer, 0)
                if (read < 0) break
                if (read == 0) {
                    session.upstream.shutdownOutput()
                    break
                }
                session.lastActivity = monotonicNanos()
                session.upstream.write(if (read == buffer.size) buffer else buffer.copyOf(read))
                session.lastActivity = monotonicNanos()
            }
        } catch (_: IOException) {
            session.close()
        }
    }

    private fun pipeLoopbackToTls(session: Session) {
        val buffer = ByteArray(BUFFER_BYTES)
        try {
            while (true) {
                val read = session.upstream.read(buffer)
                if (read < 0) break
                session.lastActivity = monotonicNanos()
                if (!session.tls.sendBytes(buffer, 0, read)) break
                session.lastActivity = monotonicNanos()
            }
        } catch (_: IOException) {
        }
        session.close()
    }

    private suspend fun sweepIdle() {
        val limit = idleTimeoutMs * 1_000_000L
        val scope = scope ?: return
        while (scope.isActive) {
            delay(SWEEP_INTERVAL_MS)
            val now = monotonicNanos()
            for (session in sessions.values.copyOfLive()) {
                if (now - session.lastActivity > limit) {
                    log("TLS connection closed after ${idleTimeoutMs / 1000} s with no traffic", null)
                    session.close()
                }
            }
        }
    }
}
