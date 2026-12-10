package com.fileapex.security

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class E2eeKeyScheduleTest {
    private val day = 24L * 60 * 60 * 1000
    private var clock = 1_000 * day
    private var stamp: Long? = null
    private var member = true
    private var gate = true
    private var local = "orig"
    private var original = true
    private var onChain: String? = null
    private var rotations = 0
    private val publishes = mutableListOf<String>()
    private var publishAccepted = true

    private val schedule = E2eeKeySchedule(
        isMember = { member },
        gateOpen = { gate },
        lastRotationAt = { stamp },
        noteRotation = { stamp = it },
        localKey = { local },
        isOriginalKey = { original },
        publishedKey = { onChain },
        rotate = { rotations++; local = "new$rotations"; original = false; local },
        publish = { publishes += it; if (publishAccepted) onChain = it; publishAccepted },
        now = { clock }
    )

    @Test
    fun aDeviceOutsideTheClusterDoesNothing() = runBlocking {
        member = false
        assertEquals(E2eeKeySchedule.Outcome.NOT_A_MEMBER, schedule.tick())
    }

    @Test
    fun nothingHappensWhileAnOlderBuildIsInTheCluster() = runBlocking {
        gate = false
        stamp = clock - 200 * day
        assertEquals(E2eeKeySchedule.Outcome.WAITING, schedule.tick())
        assertEquals(0, rotations)
    }

    @Test
    fun theFirstRunOnlyStartsTheClockAndTheOriginalKeyNeedsNoRecord() = runBlocking {
        assertEquals(E2eeKeySchedule.Outcome.NOT_DUE, schedule.tick())
        assertEquals(clock, stamp)
        assertEquals(0, rotations)
        assertEquals(emptyList<String>(), publishes)
    }

    @Test
    fun aDueKeyRotatesPublishesTheNewKeyAndRestartsTheClock() = runBlocking {
        stamp = clock - 91 * day
        assertEquals(E2eeKeySchedule.Outcome.ROTATED, schedule.tick())
        assertEquals(listOf("new1"), publishes)
        assertEquals("new1", onChain)
        assertEquals(clock, stamp)
        assertEquals(E2eeKeySchedule.Outcome.NOT_DUE, schedule.tick())
        assertEquals(1, rotations)
    }

    @Test
    fun aRefusedRecordIsTriedAgainOnTheNextTickWithoutRotatingAgain() = runBlocking {
        stamp = clock - 91 * day
        publishAccepted = false
        schedule.tick()
        assertNull(onChain)
        publishAccepted = true
        assertEquals(E2eeKeySchedule.Outcome.PUBLISHED, schedule.tick())
        assertEquals("new1", onChain)
        assertEquals(1, rotations)
    }

    @Test
    fun aKeyThatTheChainHasNotHeardOfIsPublishedEvenWhenNotDue() = runBlocking {
        stamp = clock
        local = "rotated-before-a-crash"
        original = false
        assertEquals(E2eeKeySchedule.Outcome.PUBLISHED, schedule.tick())
        assertEquals("rotated-before-a-crash", onChain)
        assertEquals(0, rotations)
    }
}
