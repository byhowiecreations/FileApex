package com.fileapex.domain.presence

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.domain.peer.PeerNodeState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import com.fileapex.platform.isActiveLanConnectivity
import com.fileapex.util.NetworkUtils

class PeerOutboundRoutesTest {
    private fun peer(ip: String = "10.0.0.2", port: Int = 8080, hash: String = "") = PairedDeviceEntity(
        deviceId = "P", deviceName = "P", lastKnownIp = ip, port = port, publicKeyHash = hash, rootPath = "/data"
    )

    private fun state(id: String, hash: String = "") =
        PeerNodeState(deviceId = id, deviceName = id, port = 8080, publicKeyHash = hash)

    private class Host : RouteHost {
        var fetches = 0
        val routes = mutableMapOf<String, RouteKind>()
        override suspend fun liveDevice(deviceId: String): PairedDeviceEntity? = null
        override suspend fun markReachableOverLan(deviceId: String) {}
        override suspend fun markReachableRemote(deviceId: String, via: RouteKind) {}
        override fun noteRoute(deviceId: String, kind: RouteKind) { routes[deviceId] = kind }
        override fun clearRoute(deviceId: String) { routes.remove(deviceId) }
        override suspend fun touchLastSeenEpoch(deviceId: String) {}
        override fun msSinceReached(deviceId: String): Long? = null
        override fun recordRemoteReach(deviceId: String, via: RouteKind) {}
        override suspend fun fetchNodeState(host: String, port: Int, timeoutMs: Long): PeerNodeState {
            fetches++
            error("no network in tests")
        }
        override suspend fun pingHealth(host: String, port: Int, timeoutMs: Long) = false
    }

    @Test
    fun sameIdIsTheSameDevice() {
        assertTrue(PeerOutboundRoutes.sameDevice(peer(), state("P")))
    }

    @Test
    fun sameKeyHashUnderAnotherIdIsTheSameDevice() {
        assertTrue(PeerOutboundRoutes.sameDevice(peer(hash = "h"), state("Q", hash = "h")))
    }

    @Test
    fun blankHashNeverMatchesAnotherId() {
        assertFalse(PeerOutboundRoutes.sameDevice(peer(hash = ""), state("Q", hash = "")))
        assertFalse(PeerOutboundRoutes.sameDevice(peer(hash = "h"), state("Q", hash = "other")))
    }

    @Test
    fun publicOrMissingAddressIsNeverAskedOnTheLan() = runBlocking {
        val host = Host()
        val routes = PeerOutboundRoutes(host)
        assertNull(routes.verifiedLanEndpoint(peer(ip = "8.8.8.8")))
        assertNull(routes.verifiedLanEndpoint(peer(ip = "")))
        assertNull(routes.verifiedLanEndpoint(peer(port = 0)))
        assertEquals(0, host.fetches)
    }

    /** An iPhone that just woke up reports back within the time its last silence is remembered. */
    @Test
    fun aPeerThatReportsBackIsAskedAgainRightAway() = runBlocking {
        assumeTrue("needs a network", isActiveLanConnectivity())
        val host = Host()
        val routes = PeerOutboundRoutes(host)
        val near = peer(ip = NetworkUtils.preferredLanIpv4())
        repeat(2) { assertNull(routes.verifiedLanEndpoint(near)) }
        assertEquals("a silence is remembered", 1, host.fetches)
        routes.reportedBack("P")
        routes.verifiedLanEndpoint(near)
        assertEquals(2, host.fetches)
    }

    @Test
    fun aRouteTheResolverSettlesOnIsTheOneTheLabelShows() {
        val host = Host()
        val routes = PeerOutboundRoutes(host)
        routes.routeChanged(peer(), PeerRoute(RouteKind.Lan, "10.0.0.2", 8080))
        assertEquals(RouteKind.Lan, host.routes["P"])
        routes.routeChanged(peer(), PeerRoute(RouteKind.Iroh, "127.0.0.1", 5000))
        assertEquals(RouteKind.Iroh, host.routes["P"])
    }

    @Test
    fun whenNoRouteReachesThePeerTheLabelForgetsTheOldOne() {
        val host = Host()
        val routes = PeerOutboundRoutes(host)
        routes.routeChanged(peer(), PeerRoute(RouteKind.Lan, "10.0.0.2", 8080))
        routes.routeChanged(peer(), null)
        assertNull(host.routes["P"])
    }

    @Test
    fun theStoredLanAddressIsNotTriedWhileTheResolverHasMarkedLanFailed() {
        assertEquals(PeerLanReachabilityVerdict.Direct("10.0.0.2", 8080), PeerOutboundRoutes.storedLanFallback(peer(), lanFailed = false))
        assertNull(PeerOutboundRoutes.storedLanFallback(peer(), lanFailed = true))
        assertNull(PeerOutboundRoutes.storedLanFallback(peer(ip = "8.8.8.8"), lanFailed = false))
        assertNull(PeerOutboundRoutes.storedLanFallback(peer(port = 0), lanFailed = false))
    }

    @Test
    fun aFailedRouteStaysMarkedUntilItsTimeRunsOut() {
        var now = 0L
        val resolver = PeerRouteResolver(probes = object : PeerRouteProbes {
            override fun networkAvailable() = true
            override suspend fun lan(peer: PairedDeviceEntity): PeerRoute? = null
            override fun tailnetEnabled() = false
            override fun tailnetPeerOnline(peer: PairedDeviceEntity) = false
            override suspend fun tailnet(peer: PairedDeviceEntity): PeerRoute? = null
            override fun irohUsable(peer: PairedDeviceEntity) = false
            override suspend fun iroh(peer: PairedDeviceEntity): PeerRoute? = null
        }, now = { now })
        assertFalse(resolver.hasFailed(peer(), RouteKind.Lan))
        resolver.routeFailed(peer(), RouteKind.Lan)
        assertTrue(resolver.hasFailed(peer(), RouteKind.Lan))
        now = PeerRouteResolver.FAILED_ROUTE_TTL_MS + 1
        assertFalse(resolver.hasFailed(peer(), RouteKind.Lan))
    }
}
