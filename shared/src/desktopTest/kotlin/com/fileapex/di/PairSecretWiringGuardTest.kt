package com.fileapex.di

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** FA-116: what starts the pair secret agreement in the running app, and that only post-quantum TLS carries it. */
class PairSecretWiringGuardTest {
    private fun source(path: String) = File("src/commonMain/kotlin/com/fileapex/$path").readText()
    private val start = source("di/MembershipWiring.kt").substringAfter("fun start(")
    private val wiring = source("di/PairSecretWiring.kt")

    @Test
    fun theScheduleRunsTheAgreement() = assertTrue(start.contains("running.pairSecrets?.sync?.run()"))

    @Test
    fun aDeviceThatComesOnlineIsAskedAfterItsChainAndBeforeTheRecordKey() {
        val online = start.substringAfter("onlineIds.collect").substringBefore("known = ids")
        val steps = listOf("reconcile(it)", "pairSecrets?.sync?.cameOnline(it)", "clusterKeySync?.cameOnline(it)").map(online::indexOf)
        assertTrue(steps.toString(), steps.all { it >= 0 } && steps == steps.sorted())
    }

    @Test
    fun theMembershipLoopChecksAfterTheChainWasApplied() =
        assertTrue(start.indexOf("running.chainTick.tick") in 0 until start.indexOf("running.pairSecrets?.sync?.poke()"))

    @Test
    fun nothingIsBuiltWhereTlsIsNotPostQuantum() = assertTrue(wiring.contains("if (!postQuantumTls()) return null"))

    @Test
    fun onlyAnActiveMemberHasAKeyToAgreeWith() = assertTrue(wiring.contains("?.active == true"))

    @Test
    fun theRecordKeyIsRenewedAfterAnAgreementAndOnTheSchedule() {
        assertTrue(source("di/MembershipWiring.kt").substringBefore("fun start(").contains("keyRenewal.check()"))
        assertTrue(start.contains("running.clusterKeyRenewal?.check()"))
    }

    @Test
    fun theAnnouncementCarriesAndReadsTheRecordKeyOnlyThroughTheHandover() {
        val announcement = source("security/tls/TlsPinAnnouncement.kt")
        assertTrue(announcement.contains("ClusterKeyHandover.fromSender("))
        assertTrue(!announcement.contains("ClusterRecordKey.fromJson("))
    }
}
