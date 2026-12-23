package com.fileapex.domain.presence

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.domain.peer.PeerNodeState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MdnsPeerMatcherTest {
    private fun device(id: String, ip: String = "", hash: String = "") = PairedDeviceEntity(
        deviceId = id, deviceName = id, lastKnownIp = ip, port = 8080, publicKeyHash = hash, rootPath = "/data"
    )

    private class Roster(val rows: List<PairedDeviceEntity>, val state: PeerNodeState? = null) : MdnsRosterHost {
        val applied = mutableListOf<String>()
        override suspend fun device(deviceId: String) = rows.firstOrNull { it.deviceId == deviceId }
        override suspend fun devices() = rows
        override suspend fun fetchNodeState(host: String, port: Int, timeoutMs: Long): PeerNodeState = state ?: error("down")
        override suspend fun applyNodeState(state: PeerNodeState, rosterDeviceId: String) { applied += rosterDeviceId }
    }

    private fun state(id: String, hash: String = "") = PeerNodeState(deviceId = id, deviceName = id, port = 8080, publicKeyHash = hash)

    @Test
    fun hintedIdWins() = runBlocking {
        val roster = Roster(listOf(device("A"), device("B", ip = "10.0.0.5")))
        assertEquals("A", MdnsPeerMatcher(roster).resolve("10.0.0.5", 8080, " A ")?.deviceId)
    }

    @Test
    fun storedAddressMatchesWithoutAHint() = runBlocking {
        val roster = Roster(listOf(device("B", ip = "10.0.0.5")))
        assertEquals("B", MdnsPeerMatcher(roster).resolve("10.0.0.5", 8080, null)?.deviceId)
    }

    @Test
    fun blankAddressRowIsMatchedByTheKeyHashFromIdentity() = runBlocking {
        val roster = Roster(listOf(device("OLD", hash = "h")), state("NEW", hash = "h"))
        assertEquals("OLD", MdnsPeerMatcher(roster).resolve("10.0.0.9", 8080, null)?.deviceId)
        assertEquals(listOf("OLD"), roster.applied)
    }

    @Test
    fun unknownDeviceAndUnreachableHostGiveNothing() = runBlocking {
        assertNull(MdnsPeerMatcher(Roster(listOf(device("A")), state("Z", hash = "x"))).resolve("10.0.0.9", 8080, null))
        assertNull(MdnsPeerMatcher(Roster(listOf(device("A")))).resolve("10.0.0.9", 8080, null))
    }

    private class CountingRoster(rows: List<PairedDeviceEntity>, state: PeerNodeState? = null) : MdnsRosterHost {
        val inner = Roster(rows, state)
        var probes = 0
        override suspend fun device(deviceId: String) = inner.device(deviceId)
        override suspend fun devices() = inner.devices()
        override suspend fun fetchNodeState(host: String, port: Int, timeoutMs: Long): PeerNodeState { probes++; return inner.fetchNodeState(host, port, timeoutMs) }
        override suspend fun applyNodeState(state: PeerNodeState, rosterDeviceId: String) = inner.applyNodeState(state, rosterDeviceId)
    }

    @Test
    fun withoutProbingAnIdThatIsNotInTheRosterIsNeverAskedForItsIdentity() = runBlocking {
        val roster = CountingRoster(listOf(device("A", hash = "h")), state("Z", hash = "h"))
        assertNull(MdnsPeerMatcher(roster, probeUnknownIds = false).resolve("10.0.0.9", 8080, "fx-other-cluster"))
        assertEquals(0, roster.probes)
    }

    @Test
    fun withoutProbingKnownIdsAndStoredAddressesStillMatch() = runBlocking {
        val roster = CountingRoster(listOf(device("A"), device("B", ip = "10.0.0.5")))
        val matcher = MdnsPeerMatcher(roster, probeUnknownIds = false)
        assertEquals("A", matcher.resolve("10.0.0.7", 8080, "A")?.deviceId)
        assertEquals("B", matcher.resolve("10.0.0.5", 8080, "fx-renamed")?.deviceId)
        assertEquals(0, roster.probes)
    }

    @Test
    fun probingStaysOnByDefaultForAnUnknownId() = runBlocking {
        val roster = CountingRoster(listOf(device("OLD", hash = "h")), state("NEW", hash = "h"))
        assertEquals("OLD", MdnsPeerMatcher(roster).resolve("10.0.0.9", 8080, "NEW")?.deviceId)
        assertEquals(1, roster.probes)
    }

    /** Two installs on one computer share its address: the port of one must never be stored as the port of the other. */
    @Test
    fun anUnknownIdAtAKnownAddressOnAnotherPortIsNotThatDevice() = runBlocking {
        val rows = listOf(device("MAC", ip = "10.0.0.5").copy(port = 23201))
        assertNull(MdnsPeerMatcher(CountingRoster(rows), probeUnknownIds = false).resolve("10.0.0.5", 8080, "fx-simulator"))
        val other = CountingRoster(rows, state("fx-simulator", hash = "x"))
        assertNull(MdnsPeerMatcher(other).resolve("10.0.0.5", 8080, "fx-simulator"))
        assertEquals(emptyList<String>(), other.inner.applied)
    }

    @Test
    fun anUnnamedAnnouncementOnAnotherPortIsAskedWhoItIs() = runBlocking {
        val rows = listOf(device("MAC", ip = "10.0.0.5").copy(port = 23201))
        assertNull(MdnsPeerMatcher(CountingRoster(rows, state("other"))).resolve("10.0.0.5", 8080, null))
        assertEquals("MAC", MdnsPeerMatcher(CountingRoster(rows, state("MAC"))).resolve("10.0.0.5", 8080, null)?.deviceId)
    }
}
