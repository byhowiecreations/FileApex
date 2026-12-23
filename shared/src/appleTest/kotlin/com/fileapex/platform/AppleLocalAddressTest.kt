package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppleLocalAddressTest {
    @Test fun onlyWifiAndEthernetInterfacesCountAsTheLan() {
        listOf("en0", "en1", "en12").forEach { assertTrue(isAppleLanDataInterface(it), it) }
        listOf("lo0", "pdp_ip0", "utun3", "awdl0", "llw0", "bridge100", "anpi0", "ap1", "gif0", "stf0", "ipsec0").forEach { assertFalse(isAppleLanDataInterface(it), it) }
    }

    @Test fun theAddressesAreUsableIpv4AndTheActiveOnesAreAmongThem() {
        val all = localIpv4Addresses()
        val active = activeLanIpv4Addresses()
        (all + active).forEach {
            assertTrue(Regex("""\d+\.\d+\.\d+\.\d+""").matches(it), it)
            assertFalse(it.startsWith("127.") || it.startsWith("169.254.") || it == "0.0.0.0", it)
        }
        assertTrue(all.containsAll(active))
        assertEquals(all.distinct(), all)
    }

    @Test fun connectivityFollowsTheAddresses() {
        assertEquals(activeLanIpv4Addresses().isNotEmpty(), isActiveLanConnectivity())
        assertEquals(localIpv4Addresses().isNotEmpty(), hasUsableNetwork())
        assertTrue(!isActiveLanConnectivity() || hasUsableNetwork())
    }
}
