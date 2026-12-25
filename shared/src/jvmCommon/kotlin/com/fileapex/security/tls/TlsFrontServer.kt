package com.fileapex.security.tls

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Accepts a client certificate only when its public key pin belongs to a paired device. Dates are ignored.
 * [allowUnpinned] lets a key nobody has paired yet complete the handshake (while this device shows its pairing
 * screen); [TlsFrontServer] then limits such a connection to the secure pairing route.
 */
class PinningClientTrustManager(
    private val directory: TlsPeerDirectory,
    private val allowUnpinned: () -> Boolean = { false }
) : X509ExtendedTrustManager() {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = verify(chain)
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = verify(chain)
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = verify(chain)

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = unsupported()
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = unsupported()
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = unsupported()

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    private fun unsupported(): Nothing = throw CertificateException("server verification is not handled here")

    private fun verify(chain: Array<out X509Certificate>?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("no client certificate")
        if (leaf.publicKey.algorithm != "EC") throw CertificateException("unsupported key type")
        val pin = TlsPin.of(leaf.publicKey)
        if (directory.deviceIdForPin(pin) == null && directory.revokedDeviceIdForPin(pin) == null && !allowUnpinned()) {
            throw CertificateException("client key is not pinned")
        }
    }
}

/**
 * TLS listener in front of the Ktor CIO server, which cannot terminate TLS. Each accepted connection is
 * authenticated by client-certificate pin, registered in [TlsBridgeRegistry] under its loopback source
 * port, and piped to [bridgePort] with bounded buffers. A connection with no traffic in either direction for
 * [idleTimeoutMs] is closed, so a silent peer cannot hold a socket and a thread forever.
 *
 * Where the platform lets this app choose the key exchange, the client's first message is read before TLS answers it: a
 * device that offers a post-quantum group is held to one, and X25519 alone is left to an older iPhone and to pairing.
 */
class TlsFrontServer(
    private val identity: () -> TlsIdentity,
    private val directory: TlsPeerDirectory,
    private val bindHost: String,
    private val preferredPort: Int,
    override val bridgePort: Int,
    private val idleTimeoutMs: Long = IDLE_TIMEOUT_MS,
    private val sweepIntervalMs: Long = SWEEP_INTERVAL_MS,
    private val allowUnpinned: () -> Boolean = { false },
    private val log: (String, Throwable?) -> Unit
) : TlsFront {
    private val running = AtomicBoolean(false)
    private val slots = Semaphore(MAX_CONNECTIONS)
    private val open = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Socket, Boolean>())
    private val threadIds = AtomicInteger()
    /** Same behavior as a cached pool, but an idle thread leaves after [WORKER_KEEP_ALIVE_SECONDS] instead of 60 s. */
    private val pool = java.util.concurrent.ThreadPoolExecutor(
        0, Int.MAX_VALUE, WORKER_KEEP_ALIVE_SECONDS, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue()
    ) { runnable ->
        Thread(runnable, "tls-front-${threadIds.incrementAndGet()}").apply { isDaemon = true }
    }
    private val sessions = java.util.concurrent.ConcurrentHashMap<SSLSocket, BridgedPeer>()
    private val lastActivity = java.util.concurrent.ConcurrentHashMap<SSLSocket, AtomicLong>()
    private var sweeper: java.util.concurrent.ScheduledExecutorService? = null
    private var server: ServerSocket? = null
    private lateinit var context: SSLContext

    override fun start(): Int {
        check(running.compareAndSet(false, true)) { "TLS front already started" }
        try {
            val socket = createServerSocket()
            server = socket
            pool.execute { acceptLoop(socket) }
            sweeper = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "tls-front-idle").apply { isDaemon = true }
            }.also { it.scheduleWithFixedDelay(::closeIdle, sweepIntervalMs, sweepIntervalMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
            log("TLS front listening on port ${socket.localPort}, bridge ${bridgePort}", null)
            return socket.localPort
        } catch (e: Exception) {
            running.set(false)
            throw e
        }
    }

    override fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            server?.close()
        } catch (_: java.io.IOException) {
        }
        sweeper?.shutdownNow()
        closeAll(open)
        open.clear()
        pool.shutdownNow()
        log("TLS front stopped", null)
    }

    private fun closeIdle() {
        val limitNanos = idleTimeoutMs * 1_000_000L
        val now = System.nanoTime()
        for ((socket, last) in lastActivity) {
            if (now - last.get() > limitNanos) {
                log("TLS connection closed after ${idleTimeoutMs / 1000} s with no traffic", null)
                try {
                    socket.close()
                } catch (_: java.io.IOException) {
                }
            }
        }
    }

    /** Closes connections whose device or pin is no longer in the directory (unpaired, re-keyed). */
    fun revalidate() {
        for ((socket, peer) in sessions) {
            val current = if (peer.revokedOnly) directory.revokedDeviceIdForPin(peer.pin) else directory.deviceIdForPin(peer.pin)
            if (!peer.pairingOnly && current != peer.deviceId) {
                log("TLS connection dropped: peer ${peer.deviceId} no longer pinned", null)
                try {
                    socket.close()
                } catch (_: java.io.IOException) {
                }
            }
        }
    }

    private fun createServerSocket(): ServerSocket {
        val id = identity()
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("tls", id.privateKey, KEY_PASSWORD, arrayOf(id.certificate))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keyStore, KEY_PASSWORD) }.keyManagers
        context = TlsContexts.newContext()
        context.init(keyManagers, arrayOf<TrustManager>(PinningClientTrustManager(directory, allowUnpinned)), null)
        val address = InetAddress.getByName(bindHost)
        fun listen(port: Int): ServerSocket =
            if (tlsAfterHello != null) ServerSocket(port, BACKLOG, address) else context.serverSocketFactory.createServerSocket(port, BACKLOG, address)
        val socket = try {
            listen(preferredPort)
        } catch (e: IOException) {
            log("TLS port $preferredPort unavailable, using an ephemeral port", e)
            listen(0)
        }
        if (socket !is SSLServerSocket) return socket
        socket.needClientAuth = true
        socket.enabledProtocols = preferredProtocols(socket.supportedProtocols)
        TlsContexts.strengthen(socket)
        return socket
    }

    /** Answers [raw]'s first TLS message; the second value is true when the peer was let on with X25519 alone and still has to prove it may. */
    private fun secured(raw: Socket): Pair<SSLSocket, Boolean> {
        val answer = tlsAfterHello ?: return raw as SSLSocket to false
        val hello = ClientHello.read(raw.getInputStream())
        val classical = (directory.hasClassicalPeers || allowUnpinned()) && ClientHello.offersClassicalOnly(hello)
        val socket = answer(context, raw, hello)
        socket.useClientMode = false
        socket.needClientAuth = true
        socket.enabledProtocols = preferredProtocols(socket.supportedProtocols)
        TlsContexts.strengthen(socket, if (classical) TlsContexts.KeyExchange.Classical else TlsContexts.KeyExchange.PostQuantum)
        return socket to classical
    }

    private fun mayStayClassical(standing: PeerStanding): Boolean = when (standing) {
        is PeerStanding.Paired -> directory.usesClassicalKeyExchange(standing.deviceId)
        is PeerStanding.Revoked -> directory.usesClassicalKeyExchange(standing.deviceId)
        PeerStanding.PairingOnly -> true
        PeerStanding.Rejected -> false
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (running.get()) log("TLS accept failed", e)
                return
            }
            if (!slots.tryAcquire()) {
                try {
                    client.close()
                } catch (_: java.io.IOException) {
                }
                continue
            }
            try {
                pool.execute { handle(client) }
            } catch (e: Exception) {
                log("TLS connection refused: ${e.javaClass.simpleName}", null)
                slots.release()
                try {
                    client.close()
                } catch (_: java.io.IOException) {
                }
            }
        }
    }

    private fun handle(accepted: Socket) {
        var client: SSLSocket? = null
        var upstream: Socket? = null
        var sourcePort = -1
        try {
            open.add(accepted)
            accepted.soTimeout = HANDSHAKE_TIMEOUT_MS
            val (socket, classical) = secured(accepted)
            client = socket
            socket.startHandshake()
            val leaf = socket.session.peerCertificates.firstOrNull() as? X509Certificate ?: run {
                log("TLS client sent no certificate", null)
                return
            }
            val pin = TlsPin.of(leaf.publicKey)
            val standing = PeerStanding.of(directory.deviceIdForPin(pin), directory.revokedDeviceIdForPin(pin), allowUnpinned())
            if (standing == PeerStanding.Rejected) {
                log("TLS client key ${TlsPin.forLog(pin)} is not pinned", null)
                return
            }
            if (classical && !mayStayClassical(standing)) {
                log("TLS client key ${TlsPin.forLog(pin)} offered no post-quantum key exchange", null)
                return
            }
            val deviceId = when (standing) {
                is PeerStanding.Paired -> standing.deviceId
                is PeerStanding.Revoked -> standing.deviceId
                else -> ""
            }
            socket.soTimeout = 0
            socket.tcpNoDelay = true
            socket.keepAlive = true
            val up = Socket(BRIDGE_ADDRESS, bridgePort).also { upstream = it; open.add(it) }
            up.tcpNoDelay = true
            sourcePort = up.localPort
            val peer = BridgedPeer(deviceId, pin, socket.inetAddress.hostAddress.orEmpty().substringBefore('%'), pairingOnly = standing == PeerStanding.PairingOnly, revokedOnly = standing is PeerStanding.Revoked)
            TlsBridgeRegistry.register(sourcePort, peer)
            sessions[socket] = peer
            val activity = AtomicLong(System.nanoTime()).also { lastActivity[socket] = it }
            val toServer = pool.submit { pipe(socket, up, closeTargetOutputOnly = true, activity) }
            pipe(up, socket, closeTargetOutputOnly = false, activity)
            toServer.cancel(true)
        } catch (e: Exception) {
            if (running.get()) log("TLS connection ended: ${e.javaClass.simpleName}", if (e is IOException) null else e)
        } finally {
            if (sourcePort > 0) TlsBridgeRegistry.unregister(sourcePort)
            client?.let {
                sessions.remove(it)
                lastActivity.remove(it)
            }
            try {
                (client ?: accepted).close()
            } catch (_: java.io.IOException) {
            }
            try {
                upstream?.close()
            } catch (_: java.io.IOException) {
            }
            open.remove(accepted)
            upstream?.let(open::remove)
            slots.release()
        }
    }

    private fun pipe(from: Socket, to: Socket, closeTargetOutputOnly: Boolean, activity: AtomicLong) {
        val buffer = ByteArray(BUFFER_BYTES)
        try {
            val input = from.getInputStream()
            val output = to.getOutputStream()
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                activity.set(System.nanoTime())
                output.write(buffer, 0, read)
                activity.set(System.nanoTime())
            }
            if (closeTargetOutputOnly) to.shutdownOutput() else to.close()
        } catch (_: IOException) {
            try {
                from.close()
            } catch (_: java.io.IOException) {
            }
            try {
                to.close()
            } catch (_: java.io.IOException) {
            }
        }
    }

    internal companion object {
        /** The bridge connector listens on 127.0.0.1; Android's getLoopbackAddress() can return ::1. */
        val BRIDGE_ADDRESS: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        const val MAX_CONNECTIONS = 64
        const val WORKER_KEEP_ALIVE_SECONDS = 3L
        const val BACKLOG = 50
        const val HANDSHAKE_TIMEOUT_MS = 10_000
        const val IDLE_TIMEOUT_MS = 5 * 60_000L
        const val SWEEP_INTERVAL_MS = 30_000L
        const val BUFFER_BYTES = 64 * 1024

        /** Iterates the live set; a snapshot through size and next() fails when a handler removes its socket in between. */
        fun closeAll(sockets: Collection<Socket>) {
            for (socket in sockets) {
                try {
                    socket.close()
                } catch (_: java.io.IOException) {
                }
            }
        }
        private val KEY_PASSWORD = "fileapex".toCharArray()

        /** TLS 1.3 where the platform has it. Android 8 to 9 only offer 1.2; pin and client auth still apply. */
        fun preferredProtocols(supported: Array<String>): Array<String> =
            if ("TLSv1.3" in supported) arrayOf("TLSv1.3") else arrayOf("TLSv1.2")
    }
}
