package com.fileapex.di

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** FA-117: the key exchange existed but paired members never reached it, so what starts it is pinned here. */
class ClusterKeySyncWiringGuardTest {
    private fun source(path: String) = File("src/commonMain/kotlin/com/fileapex/$path").readText()
    private val start = source("di/MembershipWiring.kt").substringAfter("fun start(")

    @Test
    fun theScheduleRunsTheExchange() = assertTrue(start.contains("running.clusterKeySync?.run()"))

    @Test
    fun aDeviceThatComesOnlineIsAskedAfterItsChainWasReadFirst() {
        val online = start.substringAfter("onlineIds.collect").substringBefore("known = ids")
        assertTrue(online.indexOf("reconcile(it)") in 0 until online.indexOf("clusterKeySync?.cameOnline(it)"))
    }

    @Test
    fun theMembershipLoopChecksAfterTheChainWasApplied() =
        assertTrue(start.indexOf("running.chainTick.tick") in 0 until start.indexOf("running.clusterKeySync?.poke()"))

    @Test
    fun aChangedKeyIsPassedOn() =
        assertTrue(source("cloud/seal/CloudRecordResealer.kt").substringAfter("onChanged = {").contains("clusterKeySync?.poke()"))
}
