package com.fileapex.network

import com.fileapex.domain.pairing.PairingBeacon
import com.fileapex.util.NetworkUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import com.fileapex.platform.DesktopPlatformPaths
import org.junit.Test

class PairingBonjourTransportTest {
    @Test
    fun anAdvertisedPairingIsFoundWithItsFieldsAndWithdrawnWhenStopped() {
        assumeFalse("macOS browses through the native tray, which a unit test does not load", DesktopPlatformPaths.isMacOs())
        assumeTrue("needs a LAN address", NetworkUtils.isUsableLanIpv4(NetworkUtils.preferredLanIpv4()))
        val beacon = PairingBeacon(
            deviceName = "Bonjour test", ipAddress = NetworkUtils.preferredLanIpv4(), port = 48_211, timestamp = 0,
            deviceId = "fx-bonjourpairtest${System.nanoTime()}", pinRequired = true, tlsPin = "sha256/test", tlsPort = 48_212
        )
        val found = AtomicReference<PairingBeacon?>()
        val foundLatch = CountDownLatch(1)
        val lostLatch = CountDownLatch(1)
        val lostPrefix = AtomicReference<String?>()
        PairingBonjourTransport.startBrowse(
            onFound = { if (it.deviceId == beacon.deviceId) { found.set(it); foundLatch.countDown() } },
            onLost = { if (beacon.deviceId.startsWith(it)) { lostPrefix.set(it); lostLatch.countDown() } }
        )
        try {
            PairingBonjourTransport.advertise(beacon)
            assertTrue("not found in time", foundLatch.await(30, TimeUnit.SECONDS))
            val seen = found.get()!!
            assertEquals(beacon.deviceName, seen.deviceName)
            assertEquals(beacon.port, seen.port)
            assertEquals(beacon.tlsPin, seen.tlsPin)
            assertEquals(beacon.tlsPort, seen.tlsPort)
            assertEquals(true, seen.pinRequired)
            PairingBonjourTransport.stopAdvertise()
            assertTrue("withdrawal not seen", lostLatch.await(30, TimeUnit.SECONDS))
        } finally {
            PairingBonjourTransport.stopAdvertise()
            PairingBonjourTransport.stopBrowse()
        }
    }
}
