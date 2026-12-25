package com.fileapex.domain.presence

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.di.FileApexServices
import com.fileapex.iroh.IrohReachabilityCache
import com.fileapex.iroh.IrohRuntime
import com.fileapex.iroh.IrohSweepPolicy
import com.fileapex.domain.peer.PeerNodeState
import com.fileapex.network.PeerLanHttpPolicy
import com.fileapex.platform.hasUsableNetwork
import com.fileapex.platform.isActiveLanConnectivity
import com.fileapex.tailscale.TailscaleNodeRuntime
import com.fileapex.tailscale.tailnetPeerIsOnline
import com.fileapex.util.NetworkUtils
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import com.fileapex.concurrent.ConcurrentHashMap

internal interface RouteHost {
    suspend fun liveDevice(deviceId: String): PairedDeviceEntity?
    suspend fun markReachableOverLan(deviceId: String)
    suspend fun markReachableRemote(deviceId: String, via: RouteKind)
    fun noteRoute(deviceId: String, kind: RouteKind)
    fun clearRoute(deviceId: String)
    suspend fun touchLastSeenEpoch(deviceId: String)
    fun msSinceReached(deviceId: String): Long?
    fun recordRemoteReach(deviceId: String, via: RouteKind)
    suspend fun fetchNodeState(host: String, port: Int, timeoutMs: Long): PeerNodeState
    suspend fun pingHealth(host: String, port: Int, timeoutMs: Long): Boolean
}

internal class PeerOutboundRoutes(
    private val host: RouteHost,
    private val stats: PresenceProbeStats = PresenceProbeStats.shared,
    private val irohBackoff: LanScanBackoff = LanScanBackoff(
        LanPresenceTiming.IROH_PROBE_BACKOFF_BASE_MS, LanPresenceTiming.IROH_PROBE_BACKOFF_MAX_MS, TimeUtils::now
    )
) {
    /** deviceId to (verified on LAN, epoch ms the answer expires). */
    private val lanDirectVerdicts = ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private val tailnetAnswers = IrohReachabilityCache(LAN_DIRECT_HIT_TTL_MS, LAN_DIRECT_MISS_TTL_MS, TimeUtils::now)

    /**
     * The one route order (LAN, Tailscale, Iroh) for calls to a peer. The tailnet check is its own ping with
     * its own result, because a shared "reached recently" flag also counts LAN and Iroh traffic.
     */
    val routes: PeerRouteResolver by lazy {
        PeerRouteResolver(probes = object : PeerRouteProbes {
            override fun networkAvailable() = hasUsableNetwork()

            override suspend fun lan(peer: PairedDeviceEntity): PeerRoute? =
                verifiedLanEndpoint(peer)?.let { PeerRoute(RouteKind.Lan, it.host, it.port) }

            override fun tailnetEnabled() = isTailscaleEnabled()

            override fun tailnetPeerOnline(peer: PairedDeviceEntity) =
                tailnetPeerIsOnline(TailscaleNodeRuntime.observedTailnetPeers(), peer.deviceId, peer.deviceName)

            override suspend fun tailnet(peer: PairedDeviceEntity): PeerRoute? = tailnetRoute(peer)

            override fun irohUsable(peer: PairedDeviceEntity) = IrohRuntime.canReach(peer.deviceId)

            override suspend fun iroh(peer: PairedDeviceEntity): PeerRoute? =
                irohVerdict(peer)?.let { PeerRoute(RouteKind.Iroh, it.host, it.port) }
        }, onRouteChange = { peer, route ->
            routeChanged(peer, route)
            if (IrohRuntime.isEnabled()) {
                val via = when (route?.kind) {
                    RouteKind.Lan -> "LAN"
                    RouteKind.Tailnet -> "Tailscale"
                    RouteKind.Iroh -> "Iroh"
                    null -> "none"
                }
                com.fileapex.iroh.IrohLog.add("route to ${com.fileapex.iroh.IrohLog.short(peer.deviceId)}: $via")
            }
        })
    }

    /** The label follows the route the resolver settles on, and shows none when no route reaches the peer. */
    internal fun routeChanged(peer: PairedDeviceEntity, route: PeerRoute?) {
        if (route == null) host.clearRoute(peer.deviceId) else host.noteRoute(peer.deviceId, route.kind)
    }

    suspend fun resolveOutboundEndpoint(
        peer: PairedDeviceEntity,
        use: RouteUse = RouteUse.Request
    ): PeerLanReachabilityVerdict.Direct? {
        val live = host.liveDevice(peer.deviceId) ?: peer
        routes.routeFor(live, use)?.let { return PeerLanReachabilityVerdict.Direct(it.host, it.port) }
        if (use == RouteUse.AddressExchange || !isActiveLanConnectivity()) return null
        return storedLanFallback(live, lanFailed = routes.hasFailed(live, RouteKind.Lan))
    }

    /** The Iroh bridge endpoint when the peer answered through Iroh. Marks it reachable for presence. */
    private suspend fun irohVerdict(peer: PairedDeviceEntity): PeerLanReachabilityVerdict.Direct? {
        if (!IrohRuntime.canReach(peer.deviceId)) return null
        val endpoint = IrohRuntime.reachableEndpoint(peer) ?: return null
        host.markReachableRemote(peer.deviceId, RouteKind.Iroh)
        host.touchLastSeenEpoch(peer.deviceId)
        return PeerLanReachabilityVerdict.Direct(endpoint.host, endpoint.port)
    }

    /** The tailnet route when Tailscale is on, reports the peer online and the peer answers a short ping. */
    private suspend fun tailnetRoute(peer: PairedDeviceEntity): PeerRoute? {
        if (!isTailscaleEnabled()) return null
        if (!tailnetPeerIsOnline(TailscaleNodeRuntime.observedTailnetPeers(), peer.deviceId, peer.deviceName)) return null
        val endpoint = resolvePeerEndpoint(peer, tailnetUp = true)?.takeIf { it.tailnet } ?: return null
        val answers = tailnetAnswers.check(peer.deviceId) {
            host.pingHealth(endpoint.host, endpoint.port, LanPresenceTiming.ON_DEMAND_HEALTH_TIMEOUT_MS)
        }
        if (answers) host.recordRemoteReach(peer.deviceId, RouteKind.Tailnet)
        return if (answers) PeerRoute(RouteKind.Tailnet, endpoint.host, endpoint.port) else null
    }

    /**
     * A peer the LAN pass did not reach is tried through Iroh; this is that one peer's own attempt. A peer that fails
     * is not probed again for a growing wait (per network), so a peer that is off for days costs almost nothing.
     */
    suspend fun irohProbe(peer: PairedDeviceEntity, freshMs: Long, routeJustChanged: Boolean = false) {
        if (!IrohRuntime.isUsable()) return
        // A resting endpoint is started by the reconcile loop or an explicit request, never by a presence check.
        if (!IrohRuntime.isUp() && FileApexServices.settings.irohSwitches.restWhenIdle.value) return
        val worth = IrohSweepPolicy.shouldProbe(
            canReach = IrohRuntime.canReach(peer.deviceId),
            msSinceReached = host.msSinceReached(peer.deviceId),
            freshMs = freshMs,
            onLan = isActiveLanConnectivity(),
            routeJustChanged = routeJustChanged
        )
        if (!worth) return
        val network = LanScanBackoff.currentNetworkKey()
        if (!irohBackoff.shouldScan(peer.deviceId, network)) {
            stats.skippedByBackoff()
            return
        }
        stats.sent()
        val reached = cancellableCatching("PeerOutboundRoutes: tailnetRoute") { tailnetRoute(peer) != null || irohVerdict(peer) != null }.getOrDefault(false)
        if (reached) {
            irohBackoff.recordSuccess(peer.deviceId)
        } else {
            stats.failed()
            irohBackoff.recordFailure(peer.deviceId, network)
        }
    }

    /** A connection alone proves nothing: iOS and an open tunnel keep accepting for an app that is asleep. */
    suspend fun answersAt(host: String, port: Int, onSilence: suspend (askedAtMs: Long) -> Unit): Boolean {
        val askedAt = TimeUtils.now()
        val waitMs = if (NetworkUtils.isPrivateLanPeerHost(host)) LanPresenceTiming.ON_DEMAND_HEALTH_TIMEOUT_MS else LanPresenceTiming.TUNNEL_ANSWER_TIMEOUT_MS
        val answered = this.host.pingHealth(host, port, waitMs)
        if (!answered) onSilence(askedAt)
        return answered
    }

    /** The peer contacted us, so a remembered silence on the LAN is out of date. */
    fun reportedBack(deviceId: String) {
        if (lanDirectVerdicts[deviceId]?.first == false) lanDirectVerdicts.remove(deviceId)
    }

    /** True when the peer answers on its LAN address now; a remembered answer is not used. */
    suspend fun lanStillAnswers(peer: PairedDeviceEntity): Boolean {
        lanDirectVerdicts.remove(peer.deviceId)
        return verifiedLanEndpoint(peer) != null
    }

    /**
     * The tsnet userspace path is CPU bound and far slower than the local network, so a peer on
     * the same LAN is used directly even while Tailscale is on. The peer has to answer on its
     * stored LAN address with its own device id; a private address alone proves nothing because
     * another network can reuse it. Both answers are cached briefly so a queue of sends pays for one probe.
     * A peer on the local subnet answers in milliseconds; a stale address costs one short timeout, then
     * the miss is remembered and the next route (Tailscale, then Iroh) is tried straight away.
     */
    suspend fun verifiedLanEndpoint(peer: PairedDeviceEntity): PeerLanReachabilityVerdict.Direct? {
        val ip = peer.lastKnownIp.trim()
        val port = peer.port
        if (port <= 0 || ip.isEmpty() || !NetworkUtils.isPrivateLanPeerHost(ip)) return null
        if (!isActiveLanConnectivity() || !PeerLanHttpPolicy.canRoute(ip)) return null
        // A peer outside every local /24 cannot be answering on the LAN, so skip the probe entirely.
        if (NetworkUtils.lanBindCandidates().none { NetworkUtils.sameIpv4Slash24(it, ip) }) return null
        val now = TimeUtils.now()
        val cached = lanDirectVerdicts[peer.deviceId]
        if (cached != null && cached.second > now) {
            if (!cached.first) return null
            host.noteRoute(peer.deviceId, RouteKind.Lan)
            return PeerLanReachabilityVerdict.Direct(ip, port)
        }
        val state = cancellableCatching("PeerOutboundRoutes: host.fetchNodeState") {
            host.fetchNodeState(ip, port, LanPresenceTiming.DEVICE_DETAILS_PING_TIMEOUT_MS)
        }.getOrNull()
        val verified = state != null && sameDevice(peer, state)
        val ttl = if (verified) LAN_DIRECT_HIT_TTL_MS else LAN_DIRECT_MISS_TTL_MS
        lanDirectVerdicts[peer.deviceId] = verified to (TimeUtils.now() + ttl)
        if (!verified) return null
        host.markReachableOverLan(peer.deviceId)
        return PeerLanReachabilityVerdict.Direct(ip, port)
    }

    companion object {
        const val LAN_DIRECT_HIT_TTL_MS = 30_000L
        const val LAN_DIRECT_MISS_TTL_MS = 15_000L

        /** The address stored for a peer on a private LAN, unless the resolver just found LAN failing for it. */
        fun storedLanFallback(peer: PairedDeviceEntity, lanFailed: Boolean): PeerLanReachabilityVerdict.Direct? {
            if (lanFailed) return null
            val ip = peer.lastKnownIp.trim()
            return if (ip.isNotEmpty() && NetworkUtils.isPrivateLanPeerHost(ip) && peer.port > 0) PeerLanReachabilityVerdict.Direct(ip, peer.port) else null
        }

        fun sameDevice(peer: PairedDeviceEntity, state: PeerNodeState): Boolean {
            if (state.deviceId.trim() == peer.deviceId) return true
            val hash = peer.publicKeyHash.trim()
            return hash.isNotEmpty() && hash == state.publicKeyHash.trim()
        }
    }
}
