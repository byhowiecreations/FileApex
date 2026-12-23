package com.fileapex.network

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlin.concurrent.Volatile
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.presence.BackgroundPresenceServices
import com.fileapex.platform.syncDirectShareTargetsFromPeers
import com.fileapex.security.tls.LocalTlsInfo
import com.fileapex.security.tls.TlsFront
import com.fileapex.security.tls.TlsFrontProvider
import com.fileapex.util.cancellableCatching

/**
 * Process-wide FileApex share-server lifecycle.
 * Android FileShareServerService and desktop DesktopShareServerController must go through
 * this type so start/stop/ensure transitions share one lock (M10 / M12).
 */
object ServerLifecycleManager {
    private val lock = Lock()
    private var serverInstance: FileApexServer? = null
    private var tlsFront: TlsFront? = null
    private const val MAX_PORT_MOVES = 3

    /** Runs before each cold start so a platform can settle which port to serve on; desktop moves off a taken port here. */
    @Volatile
    var beforeBind: (() -> Unit)? = null

    /** Called when the bind failed on a port that looked free; true when it stored another port to try. Desktop moves on here. */
    @Volatile
    var afterBindFailure: ((failedPort: Int) -> Boolean)? = null

    /** Called with the port each time the share server has bound, including after a move; desktop publishes it for the browser extension's helper. */
    @Volatile
    var afterBind: ((port: Int) -> Unit)? = null

    /** Bind with address reuse; iOS sets it because a rebuilt server must get its port back while old connections linger on it. */
    @Volatile
    var reuseAddress: Boolean = false

    /** Loopback connector that trusts the identity registered under a connection's source port; 0 without a TLS front. */
    fun bridgePort(): Int = lock.withLock { tlsFront?.bridgePort ?: 0 }

    val isRunning: Boolean
        get() = lock.withLock { serverInstance?.isRunning == true }

    /**
     * Ensure a single [FileApexServer] is listening. Safe to call from UI, service, or watchdog.
     */
    fun ensureRunning(onLog: (String, Throwable?) -> Unit = defaultLog) {
        lock.withLock {
            ensureRunningLocked(onLog)
        }
    }

    /**
     * Stop the engine and clear the process instance. Idempotent.
     * @param fast When true (desktop quit), use minimal Ktor drain so the UI thread is not blocked.
     */
    fun stop(onLog: (String, Throwable?) -> Unit = defaultLog, fast: Boolean = false) {
        lock.withLock {
            stopLocked(onLog, fast)
        }
    }

    private fun ensureRunningLocked(onLog: (String, Throwable?) -> Unit) {
        val current = serverInstance
        if (current != null && current.isRunning) {
            // Already serving: advertising, shortcuts and the presence services were set up when it started.
            BackgroundPresenceServices.start()
            return
        }
        cancellableCatching { current?.stop() }.onFailure { onLog("Stopping the previous server failed", it) }
        stopTlsFrontLocked(onLog)
        cancellableCatching { beforeBind?.invoke() }.onFailure { onLog("Choosing the share port failed", it) }
        var identity = loadLocalIdentity()
        val tlsFactory = TlsFrontProvider.factory
        var server = newServer(identity, tlsFactory, onLog)
        var moves = 0
        while (true) {
            val failure = cancellableCatching { server.start() }.exceptionOrNull() ?: break
            onLog("Share server failed to start on port ${identity.sharePort}", failure)
            if (moves++ >= MAX_PORT_MOVES || !movedToAnotherPort(identity.sharePort, onLog)) return
            identity = loadLocalIdentity()
            server = newServer(identity, tlsFactory, onLog)
        }
        serverInstance = server
        cancellableCatching { afterBind?.invoke(identity.sharePort) }.onFailure { onLog("Publishing the share port failed", it) }
        val front = cancellableCatching { tlsFactory?.invoke(LanInterfaceBinding.shareServerListenHost(), server.boundBridgePort) }
            .onFailure { error -> onLog("TLS front unavailable, serving HTTP only", error) }
            .getOrNull()
        if (front != null) {
            cancellableCatching { front.start() }
                .onSuccess { tlsPort ->
                    tlsFront = front
                    LocalTlsInfo.port = tlsPort
                    com.fileapex.tailscale.TailscaleNodeRuntime.forwardTailnetTo(tlsPort)
                }
                .onFailure { error ->
                    onLog("TLS front failed to start, serving HTTP only", error)
                    cancellableCatching { front.stop() }.onFailure { stopError -> onLog("Stopping the TLS front failed", stopError) }
                }
        }
        BackgroundPresenceServices.onShareServerStarted(identity.sharePort, identity.deviceId)
        BackgroundPresenceServices.start()
        syncDirectShareTargetsFromPeers()
        FileApexServices.presenceMonitor.scheduleColdLaunchProbeOnce()
        onLog(
            "Share server ensured running on port ${identity.sharePort} " +
                "root=${identity.rootPath}",
            null
        )
    }

    /** True when the platform stored another port to try after the bind on [failedPort] failed. */
    internal fun movedToAnotherPort(failedPort: Int, onLog: (String, Throwable?) -> Unit): Boolean =
        cancellableCatching { afterBindFailure?.invoke(failedPort) == true }
            .onFailure { onLog("Choosing another share port failed", it) }
            .getOrDefault(false)

    private fun newServer(identity: LocalIdentity, tlsFactory: ((String, Int) -> TlsFront?)?, onLog: (String, Throwable?) -> Unit) = FileApexServer(
        port = identity.sharePort,
        bridgePort = if (tlsFactory != null) FileApexServer.EPHEMERAL_BRIDGE_PORT else 0,
        reuseAddress = reuseAddress,
        identityProvider = { loadLocalIdentity() },
        onPairingRespond = { scanningDevice ->
            FileApexServices.pairingCoordinator.handleInboundScanner(scanningDevice)
        },
        onPairingRespondComplete = { scanningDevice ->
            FileApexServices.pairingCoordinator.afterOutboundPair(scanningDevice)
            FileApexServices.membershipHub?.onPaired(scanningDevice.deviceId, LocalTlsInfo.pin)
            // The first key fetch ran inside the handshake, before the joiner pinned this device and was refused; keep asking until it answers.
            FileApexServices.pairingCoordinator.awaitPairingReady(scanningDevice.deviceId)
        },
        isRosterMember = { deviceId ->
            FileApexServices.deviceRepository.hasActiveDevice(deviceId)
        },
        peerAppVersion = { deviceId ->
            FileApexServices.deviceRepository.getDevice(deviceId)?.let { it.appVersion.ifBlank { it.clientVersion } }.orEmpty()
        },
        // Only peers this device reached itself are handed out: a roster is never a way to pass on hearsay.
        onListDevices = {
            // One device's hardware hash is its own to give: it is never passed on in a roster.
            FileApexServices.deviceRepository.listDevices()
                .filter { com.fileapex.domain.pairing.PeerTrustRules.reachedDirectly(it) }
                .map { it.copy(hardwareHash = "") }
        },
        localExtension = platformLocalExtensionApi(),
        onLog = onLog
    )

    private fun stopTlsFrontLocked(onLog: (String, Throwable?) -> Unit) {
        val front = tlsFront ?: return
        tlsFront = null
        LocalTlsInfo.port = 0
        com.fileapex.tailscale.TailscaleNodeRuntime.forwardTailnetTo(0)
        cancellableCatching { front.stop() }.onFailure { error -> onLog("Error while stopping TLS front", error) }
        com.fileapex.security.tls.TlsBridgeRegistry.clear()
    }

    private fun stopLocked(onLog: (String, Throwable?) -> Unit, fast: Boolean) {
        BackgroundPresenceServices.stop(fast = fast)
        stopTlsFrontLocked(onLog)
        val current = serverInstance
        serverInstance = null
        if (current != null) {
            cancellableCatching {
                if (fast) {
                    current.stop(gracePeriodMillis = 0, timeoutMillis = 250)
                } else {
                    current.stop()
                }
            }.onFailure { error -> onLog("Error while stopping share server", error) }
        }
    }

    private val defaultLog: (String, Throwable?) -> Unit = { message, error ->
        if (error != null) {
            println("ServerLifecycleManager: $message :: ${error.message}")
            error.printStackTrace()
        } else {
            println("ServerLifecycleManager: $message")
        }
    }
}
