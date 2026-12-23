package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotosCacheLeasesTest {
    @Test fun aFileIsReleasedOnlyWhenItsLastSenderIsDone() {
        val leases = PhotosCacheLeases()
        leases.hold("/c/a.jpg")
        leases.hold("/c/a.jpg")
        assertFalse(leases.release("/c/a.jpg"))
        assertTrue(leases.release("/c/a.jpg"))
    }

    @Test fun filesAreCountedSeparately() {
        val leases = PhotosCacheLeases()
        leases.hold("/c/a.jpg")
        leases.hold("/c/b.jpg")
        assertTrue(leases.release("/c/a.jpg"))
        assertEquals(true, leases.isHeld("/c/b.jpg"))
    }

    @Test fun releasingSomethingNeverHeldDoesNotDeleteIt() {
        assertFalse(PhotosCacheLeases().release("/c/x.jpg"))
    }

    @Test fun theCacheBoundIsSmallEnoughNotToDrainTheStorage() {
        assertTrue(PhotosCachePolicy.MAX_BYTES <= 512_000_000L)
    }
}
