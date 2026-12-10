package com.fileapex.iroh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IrohPeerBookRemovalTest {
    private val keyA = "a".repeat(64)
    private val keyB = "b".repeat(64)
    private val addressA = "$keyA||192.168.1.10:5000"
    private val addressB = "$keyB||192.168.1.20:6000"
    private val book = IrohPeerBook.empty().with("A", addressA).with("B", addressB)

    @Test
    fun aRemovedDeviceIsGoneByIdAndByEndpoint() {
        val after = book.without("A")

        assertNull(after.address("A"))
        assertNull(after.deviceIdFor(keyA))
        assertEquals(setOf("B"), after.deviceIds())
    }

    @Test
    fun theOtherDevicesKeepTheirEntries() {
        assertEquals(addressB, book.without("A").address("B"))
    }

    @Test
    fun theRemovalSurvivesAWriteAndReadBack() {
        val stored = book.without("A").toJson()

        val reloaded = IrohPeerBook.parse(stored)

        assertNull(reloaded.deviceIdFor(keyA))
        assertTrue("A" !in reloaded.deviceIds())
    }

    @Test
    fun removingAnUnknownDeviceChangesNothing() {
        assertSame(book, book.without("nobody"))
    }
}
