package com.fileapex.domain.peer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerPlatformNotificationTest {
    @Test
    fun onlyAndroidPhonesShareTheirNotifications() {
        assertTrue(PeerPlatform.canShareNotifications("android"))
        assertTrue("a legacy peer with no os is an Android phone", PeerPlatform.canShareNotifications(""))
        assertTrue(PeerPlatform.canShareNotifications("", "android"))
    }

    @Test
    fun iPhonesAndComputersDoNotShareNotifications() {
        assertFalse("iOS gives apps no access to other apps' notifications", PeerPlatform.canShareNotifications("ios"))
        assertFalse(PeerPlatform.canShareNotifications("", "ios"))
        assertFalse(PeerPlatform.canShareNotifications("macos"))
        assertFalse(PeerPlatform.canShareNotifications("windows"))
        assertFalse(PeerPlatform.canShareNotifications("linux"))
    }
}
