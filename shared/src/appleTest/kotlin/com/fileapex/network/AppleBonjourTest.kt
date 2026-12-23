package com.fileapex.network

import com.fileapex.platform.LocalNetworkAccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppleBonjourTest {
    private val deviceId = "fx-bonjourtest" + (1000..9999).random()

    @AfterTest fun stopAll() {
        FileApexMdnsAdvertiser.stop(fast = true)
        FileApexMdnsBrowser.stop(fast = true)
    }

    @Test fun anAdvertisedDeviceIsFoundWithItsPortAndHintedId() = runBlocking<Unit> {
        val found = CompletableDeferred<Triple<String, Int, String?>>()
        FileApexMdnsBrowser.start { host, port, hinted -> if (hinted == deviceId) found.complete(Triple(host, port, hinted)) }
        FileApexMdnsAdvertiser.start(48123, deviceId)
        val (host, port, hinted) = withTimeout(20_000) { found.await() }
        assertEquals(48123, port)
        assertEquals(deviceId, hinted)
        assertTrue(Regex("""\d+\.\d+\.\d+\.\d+""").matches(host), "not an IPv4 address: $host")
    }

    @Test fun aRegistrationTheSystemAcceptsClearsTheLocalNetworkMessage() = runBlocking<Unit> {
        LocalNetworkAccess.report(-65570)
        FileApexMdnsAdvertiser.start(48124, deviceId)
        withTimeout(20_000) { LocalNetworkAccess.denied.first { !it } }
    }

    @Test fun stoppingTheAdvertiserAndTheBrowserTwiceIsHarmless() {
        FileApexMdnsAdvertiser.stop()
        FileApexMdnsAdvertiser.stop(fast = true)
        FileApexMdnsBrowser.stop()
        FileApexMdnsBrowser.requestProbe()
        FileApexMdnsBrowser.stop(fast = true)
    }
}
