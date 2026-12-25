package com.fileapex.domain.pairing

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.network.PairingBeaconTransport
import com.fileapex.network.PairingBonjourTransport
import com.fileapex.util.NetworkUtils
import com.fileapex.util.TimeUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import com.fileapex.util.cancellableCatching

data class HostPairingBroadcastState(
    val active: Boolean = false,
    val timedOut: Boolean = false,
    val remainingMs: Long = 0L,
    val remainingLabel: String = "1:00"
)

/** The device that just finished pairing with this host, new to the roster or not. */
data class PairedJoiner(val deviceId: String, val deviceName: String)

/**
 * Host pairing-mode broadcast and joiner LAN discovery for the 6-digit pairing flow.
 */
object LanPairingDiscovery {
    private val lock = Lock()
    private var hosting = false
    private var activeSecret: String? = null
    private var failedAttempts = 0
    private var startedAtMs: Long = 0L
    private var hostTimedOut = false
    private var discoveryRefs = 0

    private val peers = DiscoveredPairingPeers(localId = ::localDeviceId)

    private val _hostState = MutableStateFlow(HostPairingBroadcastState())

    private val _hostPaired = MutableSharedFlow<PairedJoiner>(extraBufferCapacity = 8)

    /** One event per joiner the host accepted, so a screen can close even when that device was already on the roster. */
    val hostPaired: SharedFlow<PairedJoiner> = _hostPaired.asSharedFlow()

    private val _discoveredPeers = MutableStateFlow<List<PairingBeacon>>(emptyList())
    val discoveredPeers: StateFlow<List<PairingBeacon>> = _discoveredPeers.asStateFlow()

    fun tickHost(): HostPairingBroadcastState {
        var stopTransport = false
        val state = lock.withLock {
            if (!hosting) {
                HostPairingBroadcastState(timedOut = hostTimedOut, remainingLabel = "0:00")
            } else {
                val remaining = (PairingBeacon.HOST_TTL_MS - TimeUtils.millisSince(startedAtMs))
                    .coerceAtLeast(0L)
                if (remaining <= 0L) {
                    expireHostLocked()
                    stopTransport = true
                    HostPairingBroadcastState(timedOut = true, remainingLabel = "0:00")
                } else {
                    HostPairingBroadcastState(
                        active = true,
                        remainingMs = remaining,
                        remainingLabel = formatRemaining(remaining)
                    )
                }
            }
        }
        if (stopTransport) {
            stopHostTransports()
        }
        _hostState.value = state
        return state
    }

    fun startHost(payload: PairingPayload) {
        val beacon = beaconFromPayload(payload) ?: return
        lock.withLock {
            stopHostLocked(timedOut = false)
            hosting = true
            activeSecret = payload.pairingSecret.ifBlank { null }
            failedAttempts = 0
            startedAtMs = TimeUtils.now()
            hostTimedOut = false
        }
        PairingBeaconTransport.sendBeaconOnce(beacon)
        PairingBeaconTransport.startBroadcast(beacon)
        PairingBonjourTransport.advertise(beacon)
        _hostState.value = HostPairingBroadcastState(
            active = true,
            remainingMs = PairingBeacon.HOST_TTL_MS,
            remainingLabel = formatRemaining(PairingBeacon.HOST_TTL_MS)
        )
    }

    fun stopHost() {
        lock.withLock { stopHostLocked(timedOut = false) }
        stopHostTransports()
        _hostState.value = HostPairingBroadcastState(remainingLabel = "0:00")
    }

    /** True while this device is showing its pairing code (the Add Device screen is open and not timed out). */
    fun isHostingPairing(): Boolean = lock.withLock { hosting && !hostTimedOut }

    /** The QR secret a joiner must prove it holds, or null when no pairing is open or this one has no QR. */
    fun passwordFor(): ByteArray? = lock.withLock {
        if (!hosting || hostTimedOut) return null
        activeSecret?.let { SecurePairingProof.passwordFromSecret(it) }
    }

    /** A failed proof. The third one burns the code: the host has to open a new pairing. */
    fun recordFailedAttempt(): Boolean {
        val burned = lock.withLock {
            failedAttempts++
            (failedAttempts >= MAX_FAILED_ATTEMPTS).also { if (it) stopHostLocked(timedOut = false) }
        }
        if (burned) {
            stopHostTransports()
            _hostState.value = HostPairingBroadcastState(remainingLabel = "0:00")
        }
        return burned
    }

    fun onHostPairingAccepted(joiner: PairedJoiner? = null) {
        stopHost()
        joiner?.let { _hostPaired.tryEmit(it) }
    }

    fun startDiscovery() {
        val shouldStart = lock.withLock {
            discoveryRefs++
            discoveryRefs == 1
        }
        if (shouldStart) {
            PairingBeaconTransport.startListener { beacon -> onBeaconReceived(beacon) }
            PairingBonjourTransport.startBrowse(onFound = ::onBonjourFound, onLost = ::onBonjourLost)
        }
    }

    fun stopDiscovery() {
        val shouldStop = lock.withLock {
            if (discoveryRefs == 0) return
            discoveryRefs--
            discoveryRefs == 0
        }
        if (shouldStop) {
            PairingBeaconTransport.stopListener()
            PairingBonjourTransport.stopBrowse()
            lock.withLock { peers.clear() }
            _discoveredPeers.value = emptyList()
        }
    }

    fun pruneStalePeers() {
        val fresh = lock.withLock { peers.fresh(TimeUtils.now()) }
        _discoveredPeers.value = fresh
    }

    private fun localDeviceId(): String =
        cancellableCatching("LanPairingDiscovery: loadLocalIdentity") { loadLocalIdentity().deviceId }.getOrNull().orEmpty()

    private fun onBeaconReceived(beacon: PairingBeacon) {
        lock.withLock { peers.sawBeacon(beacon, TimeUtils.now()) }
        pruneStalePeers()
    }

    private fun onBonjourFound(beacon: PairingBeacon) {
        lock.withLock { peers.sawBonjour(beacon, TimeUtils.now()) }
        pruneStalePeers()
    }

    private fun onBonjourLost(deviceIdPrefix: String) {
        lock.withLock { peers.lost(deviceIdPrefix) }
        pruneStalePeers()
    }

    private fun stopHostTransports() {
        PairingBeaconTransport.stopBroadcast()
        PairingBonjourTransport.stopAdvertise()
    }

    private fun expireHostLocked() {
        hosting = false
        activeSecret = null
        hostTimedOut = true
        startedAtMs = 0L
    }

    private fun stopHostLocked(timedOut: Boolean) {
        hosting = false
        activeSecret = null
        hostTimedOut = timedOut
        startedAtMs = 0L
    }

    private fun beaconFromPayload(payload: PairingPayload): PairingBeacon? {
        if (payload.deviceId.isBlank() || !NetworkUtils.isUsableLanIpv4(payload.host)) return null
        return PairingBeacon(
            deviceName = payload.deviceName,
            ipAddress = payload.host,
            port = payload.port,
            timestamp = TimeUtils.now(),
            deviceId = payload.deviceId,
            pinRequired = payload.pinRequired,
            tlsPin = payload.tlsPin,
            tlsPort = payload.tlsPort,
            classicalKeyExchange = payload.classicalKeyExchange
        )
    }

    private fun formatRemaining(remainingMs: Long): String {
        val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
        val minutes = totalSec / 60L
        val seconds = totalSec % 60L
        return "$minutes:${seconds.toString().padStart(2, '0')}"
    }

    private const val MAX_FAILED_ATTEMPTS = 3
}
