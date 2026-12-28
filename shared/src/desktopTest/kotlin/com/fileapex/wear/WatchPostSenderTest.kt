package com.fileapex.wear

import com.fileapex.data.bulletin.BulletinSenderPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchPostSenderTest {
    @Test
    fun aWatchPostKeepsTheNameOfTheWatchEverywhere() = runBlocking {
        assertEquals("Pixel Watch", BulletinSenderPolicy.watchName("watch-1-2", "Pixel Watch"))
        assertEquals("Pixel Watch", BulletinSenderPolicy.watchName("watch-battery-node1-7", " Pixel Watch "))
    }

    @Test
    fun everyOtherPostIsNamedAfterItsDevice() {
        assertNull(BulletinSenderPolicy.watchName("msg-1-2", "Pixel Watch"))
        assertNull(BulletinSenderPolicy.watchName("watch-1-2", "  "))
    }
}
