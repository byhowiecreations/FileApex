package com.fileapex.di

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything that lets a removed device act has to be shut when the chain removes it. Each owner is named here so a new access path cannot be forgotten. */
class RemovedPeerTeardownGuardTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val wiring = File(root, "shared/src/commonMain/kotlin/com/fileapex/di/MembershipWiring.kt").readText()

    private val teardown: String = run {
        val start = wiring.indexOf("private fun tearDownRemoved(")
        assertTrue("tearDownRemoved not found", start >= 0)
        wiring.substring(start, wiring.indexOf("private val teardownScope", start))
    }

    @Test
    fun theSessionIsCleared() = assertTrue(teardown.contains("DeviceSessionManager.clearSession("))

    @Test
    fun theIrohPeerEntryAndItsOpenStreamsAreClosed() = assertTrue(teardown.contains("IrohRuntime.forgetPeer("))

    @Test
    fun theRelayTokenIsFlaggedForReview() = assertTrue(teardown.contains("irohRelay.markTokenReview("))
}
