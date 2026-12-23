package com.fileapex.domain.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingBonjourTest {
    private val beacon = PairingBeacon(
        deviceName = "Cliff's iPhone",
        ipAddress = "192.168.1.40",
        port = 8080,
        timestamp = 1L,
        deviceId = "fx-0123456789abcdef0123456789abcdef01234567",
        pinRequired = true,
        tlsPin = "sha256/AbCdEfGhIjKlMnOpQrStUvWxYz0123456789+/AbCdE=",
        tlsPort = 8081
    )

    @Test fun theServiceRecordCarriesTheBeaconFieldsButNotTheAddress() {
        val txt = PairingBonjour.txtFor(beacon)
        assertTrue("192.168.1.40" !in txt.values)
        val back = PairingBonjour.beaconFrom("192.168.1.40", 8080, txt, nowMs = 5L)
        assertEquals(beacon.copy(timestamp = 5L), back)
    }

    @Test fun everyTxtEntryFitsTheDnsLimit() {
        val long = beacon.copy(deviceName = "N".repeat(400), tlsPin = "p".repeat(400))
        PairingBonjour.txtFor(long).forEach { (key, value) -> assertTrue("$key too long", key.length + 1 + value.encodeToByteArray().size <= 255) }
    }

    @Test fun aRecordWithoutAnIdOrNameIsRefused() {
        val txt = PairingBonjour.txtFor(beacon)
        assertNull(PairingBonjour.beaconFrom("192.168.1.40", 8080, txt - "id", 1L))
        assertNull(PairingBonjour.beaconFrom("192.168.1.40", 8080, txt - "n", 1L))
        assertNull(PairingBonjour.beaconFrom("192.168.1.40", 0, txt, 1L))
        assertNull(PairingBonjour.beaconFrom("", 8080, txt, 1L))
    }

    @Test fun anUnknownVersionIsIgnoredAndMissingOptionalFieldsDefault() {
        val txt = PairingBonjour.txtFor(beacon)
        assertNull(PairingBonjour.beaconFrom("192.168.1.40", 8080, txt + ("v" to "99"), 1L))
        val minimal = mapOf("v" to "1", "n" to "Laptop", "id" to "fx-a")
        val parsed = PairingBonjour.beaconFrom("10.0.0.2", 9000, minimal, 1L)!!
        assertEquals(false, parsed.pinRequired)
        assertEquals("", parsed.tlsPin)
        assertEquals(0, parsed.tlsPort)
    }

    @Test fun theInstanceNameFitsOneDnsLabelAndRoundTripsTheId() {
        val name = PairingBonjour.serviceNameFor(beacon.deviceId)
        assertTrue(name.encodeToByteArray().size <= 63)
        assertEquals(beacon.deviceId.take(40), PairingBonjour.deviceIdFromServiceName(name))
        assertNull(PairingBonjour.deviceIdFromServiceName("FileApex-fx-1"))
    }
}

class DiscoveredPairingPeersTest {
    private fun beacon(id: String, name: String = id, ip: String = "192.168.1.5") =
        PairingBeacon(deviceName = name, ipAddress = ip, port = 8080, timestamp = 0, deviceId = id)

    @Test fun theSameDeviceHeardOnBothRoutesIsOneEntry() {
        val peers = DiscoveredPairingPeers(localId = { "me" })
        peers.sawBonjour(beacon("fx-a", "Phone"), nowMs = 0)
        peers.sawBeacon(beacon("fx-a", "Phone"), nowMs = 100)
        assertEquals(listOf("fx-a"), peers.fresh(nowMs = 200).map { it.deviceId })
    }

    @Test fun aBonjourEntryStaysUntilItIsLostButABeaconExpires() {
        val peers = DiscoveredPairingPeers(localId = { "me" })
        peers.sawBonjour(beacon("fx-a"), nowMs = 0)
        peers.sawBeacon(beacon("fx-b"), nowMs = 0)
        val later = PairingBeacon.BEACON_STALE_MS + 1
        assertEquals(listOf("fx-a"), peers.fresh(later).map { it.deviceId })
        peers.lost("fx-a")
        assertTrue(peers.fresh(later).isEmpty())
    }

    @Test fun aBeaconThatArrivesAfterBonjourDoesNotMakeTheEntryExpire() {
        val peers = DiscoveredPairingPeers(localId = { "me" })
        peers.sawBonjour(beacon("fx-a"), nowMs = 0)
        peers.sawBeacon(beacon("fx-a"), nowMs = 10)
        assertEquals(1, peers.fresh(PairingBeacon.BEACON_STALE_MS * 10).size)
    }

    @Test fun thisDeviceAndUnusableAddressesAreIgnored() {
        val peers = DiscoveredPairingPeers(localId = { "me" })
        peers.sawBonjour(beacon("me"), 0)
        peers.sawBonjour(beacon("fx-x", ip = "127.0.0.1"), 0)
        peers.sawBeacon(beacon("fx-y", ip = "169.254.3.4"), 0)
        assertTrue(peers.fresh(1).isEmpty())
    }

    @Test fun theListIsSortedByNameAndClearEmptiesIt() {
        val peers = DiscoveredPairingPeers(localId = { "me" })
        peers.sawBonjour(beacon("fx-2", "zeta"), 0)
        peers.sawBonjour(beacon("fx-1", "Alpha"), 0)
        assertEquals(listOf("Alpha", "zeta"), peers.fresh(1).map { it.deviceName })
        peers.clear()
        assertTrue(peers.fresh(1).isEmpty())
    }
}
