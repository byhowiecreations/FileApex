package com.fileapex.domain.peer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A paired iPhone or iPad reports container paths; whoever browses it sees the app's name instead. */
class PeerPlatformSandboxTest {
    @Test fun anIphoneOrIpadShowsItsTopFolderAsFileApex() {
        assertEquals("FileApex", PeerPlatform.sandboxRootLabel("ios", "iOS"))
        assertEquals("FileApex", PeerPlatform.sandboxRootLabel("", "iOS"))
        assertEquals("FileApex", PeerPlatform.sandboxRootLabel("iPadOS", ""))
    }

    @Test fun everyOtherDeviceKeepsItsRealPath() {
        assertNull(PeerPlatform.sandboxRootLabel("macos", "macOS"))
        assertNull(PeerPlatform.sandboxRootLabel("android", "Android"))
        assertNull(PeerPlatform.sandboxRootLabel("linux", ""))
        assertNull(PeerPlatform.sandboxRootLabel("", ""))
    }
}
