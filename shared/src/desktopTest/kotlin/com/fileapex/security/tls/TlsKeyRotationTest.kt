package com.fileapex.security.tls

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class TlsKeyRotationTest {
    private val day = 24L * 60 * 60 * 1000
    private var clock = 1_000 * day
    private var stamp: Long? = null
    private var rotations = 0
    private var member = true
    private var gate = true
    private var failure: Throwable? = null

    private val rotation = TlsKeyRotation(
        isMember = { member },
        gateOpen = { gate },
        lastRotationAt = { stamp },
        noteRotation = { stamp = it },
        rotate = { failure?.let { throw it }; rotations++ },
        now = { clock }
    )

    @Test
    fun aDeviceOutsideTheClusterNeverRotates() = runBlocking {
        member = false
        assertEquals(TlsKeyRotation.Outcome.NOT_A_MEMBER, rotation.tick())
        assertEquals(0, rotations)
    }

    @Test
    fun nothingRotatesWhileAnOlderBuildIsInTheCluster() = runBlocking {
        gate = false
        stamp = clock - 200 * day
        assertEquals(TlsKeyRotation.Outcome.WAITING, rotation.tick())
        assertEquals(0, rotations)
    }

    @Test
    fun theFirstRunOnlyStartsTheClockAndKeepsTheKey() = runBlocking {
        assertEquals(TlsKeyRotation.Outcome.NOT_DUE, rotation.tick())
        assertEquals(clock, stamp)
        assertEquals(0, rotations)
    }

    @Test
    fun aKeyYoungerThanNinetyDaysStays() = runBlocking {
        stamp = clock - 89 * day
        assertEquals(TlsKeyRotation.Outcome.NOT_DUE, rotation.tick())
        assertEquals(0, rotations)
    }

    @Test
    fun aKeyOfNinetyDaysRotatesOnceAndRestartsTheClock() = runBlocking {
        stamp = clock - 90 * day
        assertEquals(TlsKeyRotation.Outcome.ROTATED, rotation.tick())
        assertEquals(1, rotations)
        assertEquals(clock, stamp)
        assertEquals(TlsKeyRotation.Outcome.NOT_DUE, rotation.tick())
        assertEquals(1, rotations)
    }

    @Test
    fun aDeviceOfflineForSixMonthsRotatesOnceWhenItReturns() = runBlocking {
        stamp = clock - 180 * day
        rotation.tick()
        rotation.tick()
        assertEquals(1, rotations)
    }

    @Test
    fun aFailedRotationKeepsTheOldStampSoItIsTriedAgain() = runBlocking {
        val old = clock - 120 * day
        stamp = old
        failure = IllegalStateException("could not save")
        try {
            rotation.tick()
            fail("the failure must reach the caller")
        } catch (_: IllegalStateException) {
        }
        assertEquals(old, stamp)
        failure = null
        assertEquals(TlsKeyRotation.Outcome.ROTATED, rotation.tick())
        assertNull(failure)
    }
}
