package com.fileapex.di

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class TlsRotationWiringGuardTest {
    private fun source(path: String) = File("src/commonMain/kotlin/com/fileapex/$path").readText()

    @Test
    fun theMembershipLoopTicksTheTlsRotationAfterTheChainTick() {
        val text = source("di/MembershipWiring.kt")
        assertTrue(text.indexOf("running.chainTick.tick") < text.indexOf("running.tlsRotation?.tick()"))
        assertTrue(text.contains("TlsKeyRotation("))
    }

    @Test
    fun everyKeyRotationUsesTheSameGate() {
        assertTrue(source("di/MembershipWiring.kt").split("gateOpen = keyRecordsReadable").size == 4)
    }

    @Test
    fun theLoopTicksTheE2eeScheduleToo() {
        assertTrue(source("di/MembershipWiring.kt").contains("running.e2eeSchedule?.tick()"))
    }
}
