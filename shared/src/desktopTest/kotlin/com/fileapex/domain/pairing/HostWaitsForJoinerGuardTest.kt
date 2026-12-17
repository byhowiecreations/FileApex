package com.fileapex.domain.pairing

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The host's first fetch of a joiner's key can run before the joiner has pinned the host and is then refused; the host must keep
 * asking, as the joining side does, or it has no key for the peer until a later presence sweep finds it.
 */
class HostWaitsForJoinerGuardTest {
    @Test
    fun theHostCompletionWaitsUntilTheJoinerIsReady() {
        val source = File("src/commonMain/kotlin/com/fileapex/network/ServerLifecycleManager.kt").readText()
        val block = source.substringAfter("onPairingRespondComplete = { scanningDevice ->").substringBefore("isRosterMember")
        assertTrue(block, block.contains("awaitPairingReady(scanningDevice.deviceId)"))
    }
}
