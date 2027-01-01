package com.fileapex.ui.adaptive.simple

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Without a device to send to, the box would read "Drop files to send to" and name nobody. */
class SimpleDropBoxPolicyTest {
    @Test
    fun theBoxNeedsSomeoneToSendTo() {
        for (platform in listOf("Android", "macOS", "Windows", "Linux")) {
            assertTrue(platform, SimpleDropBoxPolicy.offered(platform, hasReceiver = true))
            assertFalse(platform, SimpleDropBoxPolicy.offered(platform, hasReceiver = false))
        }
    }

    @Test
    fun theIphoneHasNoBox() {
        assertFalse(SimpleDropBoxPolicy.offered("iOS", hasReceiver = true))
    }
}
