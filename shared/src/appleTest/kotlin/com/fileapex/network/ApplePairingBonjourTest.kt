package com.fileapex.network

import com.fileapex.domain.pairing.PairingBeacon
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ApplePairingBonjourTest {
    private val beacon = PairingBeacon(
        deviceName = "Apple pairing test", ipAddress = "192.168.1.9", port = 48_321, timestamp = 0,
        deviceId = "fx-applepairtest" + (1000..9999).random(), pinRequired = true, tlsPin = "sha256/test", tlsPort = 48_322
    )

    @AfterTest fun stopAll() {
        PairingBonjourTransport.stopAdvertise()
        PairingBonjourTransport.stopBrowse()
    }

    @Test fun anAdvertisedPairingIsFoundWithItsRecordAndWithdrawnWhenStopped() = runBlocking<Unit> {
        val found = CompletableDeferred<PairingBeacon>()
        val lost = CompletableDeferred<String>()
        PairingBonjourTransport.startBrowse(
            onFound = { if (it.deviceId == beacon.deviceId) found.complete(it) },
            onLost = { if (beacon.deviceId.startsWith(it)) lost.complete(it) }
        )
        PairingBonjourTransport.advertise(beacon)
        val seen = withTimeout(20_000) { found.await() }
        assertEquals(beacon.deviceName, seen.deviceName)
        assertEquals(beacon.port, seen.port)
        assertEquals(beacon.tlsPin, seen.tlsPin)
        assertEquals(beacon.tlsPort, seen.tlsPort)
        assertTrue(seen.pinRequired)
        assertTrue(Regex("""\d+\.\d+\.\d+\.\d+""").matches(seen.ipAddress), "not an IPv4 address: ${seen.ipAddress}")
        PairingBonjourTransport.stopAdvertise()
        withTimeout(20_000) { lost.await() }
    }

    @Test fun stoppingBeforeStartingIsHarmless() {
        PairingBonjourTransport.stopAdvertise()
        PairingBonjourTransport.stopBrowse()
        PairingBonjourTransport.stopBrowse()
    }
}
