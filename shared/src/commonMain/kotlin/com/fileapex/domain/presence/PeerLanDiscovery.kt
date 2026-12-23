package com.fileapex.domain.presence

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.domain.peer.PeerNodeState
import com.fileapex.network.FileApexClient
import com.fileapex.util.NetworkUtils
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * On-demand LAN sweep for a paired peer when its stored endpoint is stale.
 * Scans every usable local /24 (Wi‑Fi + vendor interfaces), critical for Mac↔Android when
 * one side stored the wrong Mac or phone IP.
 */
internal object PeerLanDiscovery {
    private const val BATCH_SIZE = 32
    /** Wider parallel probes when the roster row has no stored IP (full /24 within sweep budget). */
    private const val BLANK_ENDPOINT_BATCH_SIZE = 64

    suspend fun discoverPeerState(
        peer: PairedDeviceEntity,
        client: FileApexClient,
        budgetMs: Long = LanPresenceTiming.LIGHT_SWEEP_DISCOVERY_BUDGET_MS
    ): PeerNodeState? {
        val port = peer.port.takeIf { it > 0 } ?: return null
        val scanRoots = subnetScanRoots(peer)
        if (scanRoots.isEmpty()) return null

        val batchSize = if (peer.lastKnownIp.trim().isEmpty()) {
            BLANK_ENDPOINT_BATCH_SIZE
        } else {
            BATCH_SIZE
        }
        val deadlineEpochMs = TimeUtils.now() + budgetMs
        val perRootBudgetMs = (budgetMs / scanRoots.size).coerceAtLeast(1_000L)
        for (root in scanRoots) {
            if (TimeUtils.now() >= deadlineEpochMs) break
            val remainingMs = (deadlineEpochMs - TimeUtils.now()).coerceAtLeast(250L)
            val rootBudgetMs = remainingMs.coerceAtMost(perRootBudgetMs)
            val match = discoverOnSubnet(
                peer = peer,
                client = client,
                localIp = root,
                port = port,
                budgetMs = rootBudgetMs,
                batchSize = batchSize
            )
            if (match != null) return match
        }
        return null
    }

    private suspend fun discoverOnSubnet(
        peer: PairedDeviceEntity,
        client: FileApexClient,
        localIp: String,
        port: Int,
        budgetMs: Long,
        batchSize: Int
    ): PeerNodeState? {
        val deadlineEpochMs = TimeUtils.now() + budgetMs
        val candidates = orderedSubnetCandidates(localIp)
        for (batch in candidates.chunked(batchSize)) {
            if (TimeUtils.now() >= deadlineEpochMs) break
            val remainingMs = (deadlineEpochMs - TimeUtils.now()).coerceAtLeast(250L)
            val match = withTimeoutOrNull(remainingMs) {
                scanBatch(batch, port, peer, client)
            }
            if (match != null) return match
        }
        return null
    }

    /**
     * Local Wi‑Fi/Ethernet /24s first, then the peer's last stored subnet when it differs.
     * Mac often has 192.168 while a phone advertised 172.16 (or the reverse) after DHCP.
     */
    private fun subnetScanRoots(peer: PairedDeviceEntity): List<String> {
        val roots = linkedSetOf<String>()
        NetworkUtils.lanBindCandidates()
            .filter { NetworkUtils.isUsableLanIpv4(it) }
            .forEach { roots.add(it) }
        val stored = peer.lastKnownIp.trim()
        if (NetworkUtils.isUsableLanIpv4(stored) &&
            roots.none { NetworkUtils.sameIpv4Slash24(it, stored) }
        ) {
            roots.add(stored)
        }
        if (roots.isEmpty()) {
            NetworkUtils.preferredLanIpv4()
                .takeIf { NetworkUtils.isUsableLanIpv4(it) }
                ?.let { roots.add(it) }
        }
        return roots.toList()
    }

    private suspend fun scanBatch(
        hosts: List<String>,
        port: Int,
        peer: PairedDeviceEntity,
        client: FileApexClient
    ): PeerNodeState? = coroutineScope {
        hosts.map { host ->
            async(Dispatchers.IO) {
                LanSweepGate.shared.probe { probeIdentityMatch(host, port, peer, client) }
            }
        }.awaitAll().firstOrNull { it != null }
    }

    private suspend fun probeIdentityMatch(
        host: String,
        port: Int,
        peer: PairedDeviceEntity,
        client: FileApexClient
    ): PeerNodeState? {
        if (!client.pingHealth(host, port, LanPresenceTiming.ON_DEMAND_HEALTH_TIMEOUT_MS)) {
            return null
        }
        val state = cancellableCatching("PeerLanDiscovery: client.fetchPeerNodeState") {
            client.fetchPeerNodeState(host, port, LanPresenceTiming.ON_DEMAND_HEALTH_TIMEOUT_MS)
        }.getOrNull() ?: return null
        return state.takeIf { matchesPeer(peer, it) }?.let { matched ->
            matched.copy(ipAddress = matched.resolvedIpAddress.ifBlank { host })
        }
    }

    private fun matchesPeer(peer: PairedDeviceEntity, state: PeerNodeState): Boolean {
        val targetId = peer.deviceId.trim()
        if (targetId.isNotEmpty() && state.deviceId.trim() == targetId) {
            return true
        }
        val targetHash = peer.publicKeyHash.trim()
        val stateHash = state.publicKeyHash.trim()
        return targetHash.isNotEmpty() && targetHash == stateHash
    }

    private fun orderedSubnetCandidates(localIp: String): List<String> {
        val parts = localIp.split('.')
        if (parts.size != 4) return emptyList()
        val selfOctet = parts[3].toIntOrNull()?.takeIf { it in 1..254 } ?: return emptyList()
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        return buildList {
            for (delta in 1..254) {
                val lower = selfOctet - delta
                if (lower in 1..254) add("$prefix.$lower")
                val upper = selfOctet + delta
                if (upper in 1..254) add("$prefix.$upper")
            }
        }
    }
}
