package com.fileapex.membership

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key records are written only once every member runs a build that can read them (0.22.1 and newer). */
class KeyRecordGateTest {
    @Test
    fun versionsFromTheCutOffOnAreAccepted() {
        for (v in listOf("0.22.1", "0.22.1a", "v0.22.1", "0.22.2", "0.23.0", "1.0.0", "0.22.10b")) assertTrue(v, KeyRecordGate.reads(v))
    }

    @Test
    fun olderUnknownAndBlankVersionsAreNot() {
        for (v in listOf("0.22.0", "0.21.18", "0.21.99", "0.19.9c", "", "docker", "unknown", "0.22")) assertFalse(v, KeyRecordGate.reads(v))
    }

    @Test
    fun theGateOpensWhenEveryOtherActiveMemberReadsKeyRecords() {
        val versions = mapOf("phone" to "0.22.1", "node" to "0.22.3")
        assertTrue(KeyRecordGate.open("mac", setOf("mac", "phone", "node")) { versions[it].orEmpty() })
    }

    @Test
    fun oneOlderOrUnknownMemberKeepsItClosed() {
        val versions = mapOf("phone" to "0.22.1", "old" to "0.21.18")
        assertFalse(KeyRecordGate.open("mac", setOf("mac", "phone", "old")) { versions[it].orEmpty() })
        assertFalse(KeyRecordGate.open("mac", setOf("mac", "phone", "ghost")) { versions[it].orEmpty() })
    }

    @Test
    fun aDeviceAloneInItsClusterIsAlwaysReady() {
        assertTrue(KeyRecordGate.open("mac", setOf("mac")) { "" })
        assertEquals(true, KeyRecordGate.open("mac", emptySet()) { "" })
    }
}
