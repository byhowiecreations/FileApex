package com.fileapex.domain.presence

import kotlin.test.Test
import kotlin.test.assertEquals

class AppleLanTransitionMonitorTest {
    private var snapshot = setOf("172.16.16.145")
    private var fired = 0
    private val monitor = AppleLanTransitionMonitor(snapshot = { snapshot }, onTransition = { fired++ })

    @Test fun theFirstPathReportAfterStartIsNotATransition() {
        monitor.onPathUpdate()
        assertEquals(0, fired)
    }

    @Test fun anUnchangedSetOfLanAddressesDoesNotFire() {
        monitor.onPathUpdate()
        monitor.onPathUpdate()
        assertEquals(0, fired)
    }

    @Test fun aChangedSetOfLanAddressesFiresOnceAndIsThenTheNewBaseline() {
        snapshot = setOf("192.168.1.20")
        monitor.onPathUpdate()
        monitor.onPathUpdate()
        assertEquals(1, fired)
    }

    @Test fun losingTheNetworkAndComingBackFiresForEachChange() {
        snapshot = emptySet()
        monitor.onPathUpdate()
        snapshot = setOf("172.16.16.145")
        monitor.onPathUpdate()
        assertEquals(2, fired)
    }
}
