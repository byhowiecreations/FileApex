package com.fileapex.iroh

import com.fileapex.util.monotonicNanos
import com.fileapex.network.loopback.connectLoopback
import com.fileapex.network.loopback.openLoopbackServer
import com.fileapex.network.loopback.LoopbackServer
import com.fileapex.network.loopback.LoopbackConnection
import com.fileapex.concurrent.concurrentSet
import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlinx.io.IOException
import com.fileapex.concurrent.AtomicInteger
import com.fileapex.concurrent.AtomicLong
import com.fileapex.security.tls.BridgedPeer
import com.fileapex.security.tls.TlsBridgeRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.fileapex.util.cancellableCatching

class IrohBridge(
    private val link: IrohLink,
    private val serverPort: Int,
    private val isPeerAllowed: suspend (String) -> Boolean,
    private val scope: CoroutineScope,
    private val maxConcurrentStreams: Int = DEFAULT_MAX_STREAMS,
    private val bufferSize: Int = DEFAULT_BUFFER_BYTES,
    private val onPeerActive: (String) -> Unit = {},
    private val bridgePort: () -> Int = { 0 },
    private val identify: suspend (String) -> BridgedPeer? = { null },
    private val pathOf: (String) -> String? = { null },
    private val onPeerSeen: (String) -> Unit = {}
) {
    private val monitor = Lock()
    private class Listener(val server: LoopbackServer, val job: Job)

    private val listeners = mutableMapOf<String, Listener>()
    private val listenersLock = Mutex()
    private val activeInbound = AtomicInteger()
    private val openStreams = ConcurrentHashMap<String, MutableSet<() -> Unit>>()
    private var acceptJob: Job? = null

    fun start() {
        monitor.withLock {
            if (acceptJob != null) return
            acceptJob = scope.launch(Dispatchers.IO) {
                while (isActive) {
                    val inbound = link.accept() ?: break
                    handleInbound(inbound)
                }
            }
        }
    }

    /** Loopback port that reaches [peerId]. The same port comes back on repeat calls. */
    suspend fun portFor(peerId: String): Int = listenersLock.withLock {
        listeners.getOrPut(peerId) { openListener(peerId) }.server.port
    }

    suspend fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        val open = listenersLock.withLock { listeners.values.toList().also { listeners.clear() } }
        for (listener in open) {
            IrohBridgePorts.remove(listener.server.port)
            try {
                listener.server.close()
            } catch (_: IOException) {
            }
            listener.job.cancel()
        }
        link.close()
    }

    /**
     * The device behind [peerId] was removed: its loopback port closes, every stream already open with it is dropped
     * both ways, and nothing new is carried to or from it (see [isPeerAllowed]).
     */
    suspend fun revoke(peerId: String) {
        val listener = listenersLock.withLock { listeners.remove(peerId) }
        if (listener != null) {
            IrohBridgePorts.remove(listener.server.port)
            try {
                listener.server.close()
            } catch (_: IOException) {
            }
            listener.job.cancel()
        }
        openStreams.remove(peerId)?.toList()?.forEach { it() }
    }

    private fun trackOpen(peerId: String, drop: () -> Unit): () -> Unit {
        openStreams.computeIfAbsent(peerId) { concurrentSet() }.add(drop)
        return { openStreams[peerId]?.remove(drop) }
    }

    private fun openListener(peerId: String): Listener {
        val server = openLoopbackServer(BACKLOG)
        IrohBridgePorts.add(server.port)
        val job = scope.launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                scope.launch(Dispatchers.IO) { carryOutbound(client, peerId) }
            }
        }
        return Listener(server, job)
    }

    private suspend fun carryOutbound(client: LoopbackConnection, peerId: String) {
        if (!isPeerAllowed(peerId)) {
            IrohLog.add("bridge refused a request to ${IrohLog.short(peerId)}: no longer paired")
            client.closeQuietly()
            return
        }
        val stream = try {
            link.open(peerId)
        } catch (e: CancellationException) {
            client.closeQuietly()
            throw e
        } catch (e: IOException) {
            logDrop("open", e)
            client.closeQuietly()
            return
        } catch (e: IllegalStateException) {
            logDrop("open", e)
            client.closeQuietly()
            return
        } catch (e: Exception) {
            // Coroutine boundary: one failed stream must never take the listener down with it.
            logDrop("open", e)
            client.closeQuietly()
            return
        }
        val untrack = trackOpen(peerId) { client.closeQuietly(); stream.abort() }
        try {
            if (!isPeerAllowed(peerId)) {
                client.closeQuietly()
                stream.abort()
                return
            }
            pump(client, stream, requestsFromSocket = true, peerId = peerId)
        } finally {
            untrack()
        }
    }

    private suspend fun handleInbound(inbound: IrohInbound) {
        if (!isPeerAllowed(inbound.peerId)) {
            IrohLog.add("bridge refused stream from unknown ${IrohLog.short(inbound.peerId)}")
            inbound.stream.abort()
            return
        }
        if (activeInbound.incrementAndGet() > maxConcurrentStreams) {
            activeInbound.decrementAndGet()
            inbound.stream.abort()
            return
        }
        scope.launch(Dispatchers.IO) {
            var registeredPort = -1
            try {
                // The endpoint id is proven by the QUIC handshake. Entering through the bridge connector under a
                // registered source port is how the server learns which paired device this stream belongs to.
                val peer = identify(inbound.peerId)
                val bridge = bridgePort()
                val viaBridge = peer != null && bridge > 0
                val server = try {
                    connectLoopback(if (viaBridge) bridge else serverPort, CONNECT_TIMEOUT_MS)
                } catch (e: IOException) {
                    logDrop("server", e)
                    inbound.stream.abort()
                    return@launch
                }
                if (viaBridge) {
                    registeredPort = server.localPort
                    TlsBridgeRegistry.register(registeredPort, peer)
                }
                val untrack = trackOpen(inbound.peerId) { server.closeQuietly(); inbound.stream.abort() }
                try {
                    if (!isPeerAllowed(inbound.peerId)) {
                        server.closeQuietly()
                        inbound.stream.abort()
                        return@launch
                    }
                    pump(server, inbound.stream, requestsFromSocket = false, peerId = inbound.peerId)
                } finally {
                    untrack()
                }
            } finally {
                if (registeredPort > 0) TlsBridgeRegistry.unregister(registeredPort)
                activeInbound.decrementAndGet()
            }
        }
    }

    /** Copies both ways until each side has finished, then closes. A failure on either side drops both. */
    private suspend fun pump(socket: LoopbackConnection, stream: IrohStream, requestsFromSocket: Boolean, peerId: String) {
        val label = IrohLog.short(peerId)
        val direction = if (requestsFromSocket) "to" else "from"
        val startedAt = monotonicNanos()
        var answered = false
        val lastActivity = AtomicLong(startedAt)
        val sniffer = HttpExchangeSniffer(
            onStart = { request ->
                if (!requestsFromSocket) onPeerSeen(peerId)
                val what = IrohActivity.describe(request)
                if (what != IrohActivity.PRESENCE_CHECK) {
                    IrohLog.add("$what started ($direction $label)")
                    onPeerActive(peerId)
                }
            }
        ) {
            answered = true
            IrohLog.add("${IrohActivity.describe(it)} ($direction $label, ${IrohPathKind.logLabel(pathOf(peerId))}) after ${(monotonicNanos() - startedAt) / 1_000_000} ms")
        }
        val watchdog = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(WATCHDOG_TICK_MS)
                val idleMs = (monotonicNanos() - lastActivity.get()) / 1_000_000
                if (IrohStallPolicy.isStalled(0L, idleMs)) {
                    IrohLog.add("request ($direction $label) moved no bytes for ${idleMs / 1000} s: closing it")
                    socket.closeQuietly()
                    stream.abort()
                    break
                }
            }
        }
        try {
            coroutineScope {
                launch(Dispatchers.IO) {
                    guarded(socket, stream) {
                        val buffer = ByteArray(bufferSize)
                        while (true) {
                            val n = socket.read(buffer)
                            if (n < 0) break
                            val chunk = buffer.copyOf(n)
                            lastActivity.set(monotonicNanos())
                            if (requestsFromSocket) sniffer.onRequest(chunk) else sniffer.onResponse(chunk)
                            stream.write(chunk)
                        }
                        stream.finish()
                    }
                }
                launch(Dispatchers.IO) {
                    guarded(socket, stream) {
                        while (true) {
                            val chunk = stream.read(bufferSize) ?: break
                            lastActivity.set(monotonicNanos())
                            if (requestsFromSocket) sniffer.onResponse(chunk) else sniffer.onRequest(chunk)
                            socket.write(chunk)
                        }
                        finishOutput(socket)
                    }
                }
            }
        } finally {
            watchdog.cancel()
            if (!answered) {
                IrohLog.add("no HTTP response ${if (requestsFromSocket) "from" else "sent to"} $label after ${(monotonicNanos() - startedAt) / 1_000_000} ms")
            }
            socket.closeQuietly()
        }
    }

    /** Coroutine boundary: closing the socket also wakes the sibling blocked on a read. */
    private suspend fun guarded(socket: LoopbackConnection, stream: IrohStream, body: suspend () -> Unit) {
        try {
            body()
        } catch (e: CancellationException) {
            stream.abort()
            socket.closeQuietly()
            throw e
        } catch (e: IOException) {
            logDrop("pump", e)
            stream.abort()
            socket.closeQuietly()
        } catch (e: Exception) {
            // Coroutine boundary: report the class and drop only this stream.
            logDrop("pump", e)
            stream.abort()
            socket.closeQuietly()
        }
    }

    private fun logDrop(stage: String, error: Exception) {
        IrohLog.add("bridge $stage dropped: ${error::class.simpleName} ${error.message.orEmpty().take(80)}")
    }

    private fun LoopbackConnection.closeQuietly() {
        try {
            close()
        } catch (_: IOException) {
        }
    }

    companion object {
        /**
         * Half-closes the client side once the whole answer was copied. A client that already hung up (it got what it
         * needed and tore the connection down, which Android reports as ENOTCONN) leaves nothing to close: that is the
         * normal end of a request, not a dropped one.
         */
        internal fun finishOutput(socket: LoopbackConnection) {
            try {
                socket.shutdownOutput()
            } catch (_: IOException) {
                // The connection is already gone, so the half-close has no effect to report.
            }
        }


        const val DEFAULT_MAX_STREAMS = 64
        private const val WATCHDOG_TICK_MS = 10_000L
        const val DEFAULT_BUFFER_BYTES = 64 * 1024
        private const val BACKLOG = 50
        private const val CONNECT_TIMEOUT_MS = 5_000
    }
}
