package com.fileapex.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveRelayMaxMbTest {
    private val gib = 1024L * 1024L * 1024L

    @Test
    fun offersTheMegabyteChoicesThenOneTwoAndFiveGigabytes() {
        assertEquals(listOf(5, 25, 50, 100, 250, 500, 1024, 2048, 5120), DriveRelayMaxMb.entries.map { it.megabytes })
    }

    @Test
    fun theDefaultStaysFiftyMegabytes() {
        assertEquals(50, DriveRelayMaxMb.DEFAULT.megabytes)
    }

    @Test
    fun everyStoredValueLoadsAsItself() {
        DriveRelayMaxMb.entries.forEach { assertEquals(it, DriveRelayMaxMb.fromStorage(it.megabytes)) }
    }

    @Test
    fun anUnknownStoredValueFallsBackToTheDefault() {
        assertEquals(DriveRelayMaxMb.DEFAULT, DriveRelayMaxMb.fromStorage(1000))
        assertEquals(DriveRelayMaxMb.DEFAULT, DriveRelayMaxMb.fromStorage(0))
    }

    @Test
    fun gigabyteChoicesCountInBinaryGigabytesWithoutIntOverflow() {
        assertEquals(1L * gib, DriveRelayMaxMb.entries.first { it.megabytes == 1024 }.bytes)
        assertEquals(2L * gib, DriveRelayMaxMb.entries.first { it.megabytes == 2048 }.bytes)
        assertEquals(5L * gib, DriveRelayMaxMb.entries.first { it.megabytes == 5120 }.bytes)
    }

    @Test
    fun labelsReadGigabytesFromOneThousandTwentyFourMegabytesUp() {
        assertEquals(
            listOf("5 MB", "25 MB", "50 MB", "100 MB", "250 MB", "500 MB", "1 GB", "2 GB", "5 GB"),
            DriveRelayMaxMb.entries.map { it.label }
        )
        assertEquals(listOf(null, null, null, null, null, null, 1, 2, 5), DriveRelayMaxMb.entries.map { it.gigabytes })
        assertNull(DriveRelayMaxMb.Fifty.gigabytes)
    }

    @Test
    fun aSendAtTheLimitGoesThroughAndOneByteOverIsRefused() {
        val limit = DriveRelayMaxMb.Fifty
        assertFalse(limit.exceeds(limit.bytes))
        assertTrue(limit.exceeds(limit.bytes + 1))
    }

    @Test
    fun aGroupIsCheckedAgainstTheSumAndAgainstEachFile() {
        val limit = DriveRelayMaxMb.Hundred
        val half = limit.bytes / 2
        assertFalse(limit.exceeds(listOf(half, half)))
        assertTrue(limit.exceeds(listOf(half, half + 1)))
        assertTrue(limit.exceeds(listOf(limit.bytes + 1)))
        assertFalse(limit.exceeds(emptyList()))
    }

    @Test
    fun aMultiGigabyteSelectionIsSummedAsLong() {
        val limit = DriveRelayMaxMb.entries.first { it.megabytes == 5120 }
        assertFalse(limit.exceeds(listOf(2 * gib, 3 * gib)))
        assertTrue(limit.exceeds(listOf(2 * gib, 3 * gib, 1L)))
    }
}
