package com.fileapex.domain.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferTransactionIdsTest {
    @Test
    fun theSameQueueRowFileAndDeviceAlwaysGetTheSameId() {
        val first = TransferTransactionIds.forQueueRow("row-1", "docs/a.bin", "device-a")
        val second = TransferTransactionIds.forQueueRow("row-1", "docs/a.bin", "device-a")
        assertEquals(first, second)
        assertTrue(first.isNotBlank())
    }

    @Test
    fun anotherRowFileOrDeviceGetsAnotherId() {
        val base = TransferTransactionIds.forQueueRow("row-1", "docs/a.bin", "device-a")
        assertNotEquals(base, TransferTransactionIds.forQueueRow("row-2", "docs/a.bin", "device-a"))
        assertNotEquals(base, TransferTransactionIds.forQueueRow("row-1", "docs/b.bin", "device-a"))
        assertNotEquals(base, TransferTransactionIds.forQueueRow("row-1", "docs/a.bin", "device-b"))
    }

    @Test
    fun aSendWithoutAQueueRowGetsAFreshIdEveryTime() {
        val ids = (1..5).map { TransferTransactionIds.forSend(null, "docs/a.bin", "device-a") }.toSet()
        assertEquals(5, ids.size)
        assertNotEquals(
            TransferTransactionIds.forSend("", "docs/a.bin", "device-a"),
            TransferTransactionIds.forSend("", "docs/a.bin", "device-a")
        )
    }

    @Test
    fun aSendFromAQueueRowUsesTheStableId() {
        assertEquals(
            TransferTransactionIds.forQueueRow("row-1", "docs/a.bin", "device-a"),
            TransferTransactionIds.forSend("row-1", "docs/a.bin", "device-a")
        )
    }
}
