package com.fileapex.push

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the running app shares the push address, uses it and drops it. */
class PushWiringGuardTest {
    private fun source(path: String) = File("src/commonMain/kotlin/com/fileapex/$path").readText()

    @Test fun aRemovedDeviceLosesItsAddressHere() =
        assertTrue(source("di/MembershipWiring.kt").substringAfter("fun tearDownRemoved").substringBefore("\n    }\n").contains("push.forgetPeer(deviceId)"))

    @Test fun theAddressTravelsOverThePinnedLinkOnly() = assertTrue(source("di/PushWiring.kt").contains("PairSecretLink("))
}
