package com.fileapex.security.tls

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.InMemoryDeviceDao
import com.fileapex.data.device.InMemoryTlsPinStore
import com.fileapex.data.device.LocalDeviceRef
import com.fileapex.data.device.TlsPinEntry
import com.fileapex.domain.pairing.PairingBeacon
import com.fileapex.domain.pairing.PairingBonjour
import com.fileapex.domain.pairing.PairingPayload
import com.fileapex.domain.peer.PeerNodeProtocols
import com.fileapex.domain.peer.PeerNodeStateMapper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which device may use X25519 alone: a paired iPhone or iPad whose TLS has nothing stronger, by its own word. */
class ClassicalKeyExchangeTest {
    private val pin = "a".repeat(64)
    private val said = PeerNodeProtocols.DEFAULT + ClassicalKeyExchange.MARKER

    private fun device(os: String = "ios", protocols: List<String> = said, id: String = "phone") = PairedDeviceEntity(
        deviceId = id, deviceName = id, lastKnownIp = "192.168.1.9", port = 8080, publicKeyHash = "", rootPath = "/", os = os,
        tlsPin = pin, tlsPort = 8081, supportedProtocolsJson = PeerNodeStateMapper.encodeProtocols(protocols)
    )

    @After
    fun tearDown() = PeerTlsRoutes.update(emptyList())

    @Test
    fun onlyAnIphoneOrIpadWithoutPostQuantumTlsSaysSo() {
        assertEquals(listOf(ClassicalKeyExchange.MARKER), ClassicalKeyExchange.advertised(postQuantum = false, os = "ios"))
        assertEquals(emptyList<String>(), ClassicalKeyExchange.advertised(postQuantum = true, os = "ios"))
        for (os in listOf("android", "macos", "windows", "linux", "")) assertEquals(os, emptyList<String>(), ClassicalKeyExchange.advertised(postQuantum = false, os = os))
    }

    @Test
    fun aCallerIsAllowedOnlyWhenItIsAnIphoneThatSaidSo() {
        assertTrue(ClassicalKeyExchange.acceptedFrom(device()))
        assertTrue(ClassicalKeyExchange.acceptedFrom(device(os = "iPadOS")))
        assertFalse("an iPhone that never said it", ClassicalKeyExchange.acceptedFrom(device(protocols = PeerNodeProtocols.DEFAULT)))
        for (os in listOf("android", "macos", "windows", "linux", "")) assertFalse(os, ClassicalKeyExchange.acceptedFrom(device(os = os)))
    }

    @Test
    fun theRepositoryMarksThePinOfSuchADeviceAndTheDirectoryAnswersFromIt(): Unit = runBlocking {
        val repo = DeviceRepository(deviceDao = InMemoryDeviceDao(), localDeviceProvider = { LocalDeviceRef("me", emptySet()) }, pins = InMemoryTlsPinStore())
        repo.adoptFromPairing(device())
        repo.recordTlsPin("phone", pin, 8081)
        repo.adoptFromPairing(device(os = "macos", id = "mac"))
        repo.recordTlsPin("mac", "b".repeat(64), 8081)
        val directory = RosterTlsPeerDirectory().apply { refresh(repo.pinEntries()) }
        assertTrue(directory.usesClassicalKeyExchange("phone"))
        assertFalse(directory.usesClassicalKeyExchange("mac"))
        assertTrue(directory.hasClassicalPeers)
        directory.refresh(listOf(TlsPinEntry("mac", pin, "", 8081, revoked = false, signed = true)))
        assertFalse(directory.hasClassicalPeers)
        assertFalse(directory.usesClassicalKeyExchange("phone"))
    }

    @Test
    fun theRouteToSuchADeviceSaysSoAndLosesItWhenTheDeviceNoLongerDoes() {
        PeerTlsRoutes.update(listOf(device()))
        assertTrue(PeerTlsRoutes.lookup("192.168.1.9", 8080)!!.classicalKeyExchange)
        PeerTlsRoutes.update(listOf(device(protocols = PeerNodeProtocols.DEFAULT)))
        assertFalse(PeerTlsRoutes.lookup("192.168.1.9", 8080)!!.classicalKeyExchange)
    }

    @Test
    fun aHostSaysItInTheBeaconTheBonjourRecordAndTheQrCode() {
        val payload = PairingPayload(deviceId = "phone", deviceName = "iPhone", host = "192.168.1.9", port = 8080, rootPath = "", tlsPin = pin, tlsPort = 8081, classicalKeyExchange = true)
        assertTrue(PairingPayload.parse(payload.toQrText()).classicalKeyExchange)
        val beacon = PairingBeacon("iPhone", "192.168.1.9", 8080, 1L, "phone", tlsPin = pin, tlsPort = 8081, classicalKeyExchange = true)
        assertTrue(PairingBeacon.parsePacket(PairingBeacon.encodePacket(beacon).decodeToString())!!.toPairingPayload().classicalKeyExchange)
        assertTrue(PairingBonjour.beaconFrom("192.168.1.9", 8080, PairingBonjour.txtFor(beacon), 1L)!!.classicalKeyExchange)
    }

    @Test
    fun everyOtherHostSendsWhatItSentBefore() {
        val beacon = PairingBeacon("Mac", "192.168.1.9", 8080, 1L, "mac", tlsPin = pin, tlsPort = 8081)
        assertFalse("classical" in PairingBeacon.encodePacket(beacon).decodeToString())
        assertEquals(setOf("v", "n", "id", "pr", "tp", "tport"), PairingBonjour.txtFor(beacon).keys)
        assertFalse(beacon.toPairingPayload().classicalKeyExchange)
    }

    /** Before the pairing a host hides its system, so what the joiner stores must follow from what the host said. */
    @Test
    fun anOldIphoneThatHostsThePairingMayConnectAfterwards(): Unit = runBlocking {
        val scanned = device(os = "", protocols = emptyList())
        val repo = DeviceRepository(deviceDao = InMemoryDeviceDao(), localDeviceProvider = { LocalDeviceRef("me", emptySet()) }, pins = InMemoryTlsPinStore())
        repo.adoptFromPairing(ClassicalKeyExchange.pairingHost(scanned, saidIt = true))
        repo.recordTlsPin("phone", pin, 8081)
        val directory = RosterTlsPeerDirectory().apply { refresh(repo.pinEntries()) }
        assertTrue(directory.usesClassicalKeyExchange("phone"))
        assertEquals("a host that said nothing is stored as before", scanned, ClassicalKeyExchange.pairingHost(scanned, saidIt = false))
    }

    @Test
    fun aJoinerTellsTheHostWhatItIsSoItsNextConnectionIsAccepted() {
        val joiner = ClassicalKeyExchange.describe(device(os = "", protocols = emptyList()), os = "ios", protocols = said)
        assertTrue(ClassicalKeyExchange.acceptedFrom(joiner))
    }
}
