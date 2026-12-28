package com.fileapex.wear

import com.fileapex.wear.link.WatchBatteryCycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBatteryCycleTest {
    private val minute = 60_000L
    private val hour = 60 * minute

    private data class Run(val looks: Int, val alertedAt: Int?)

    /** Drains at [percentPerHour] from [from] and looks only when the plan says so. */
    private fun drain(percentPerHour: (Long) -> Double, from: Int = 100): Run {
        var now = 0L
        var exact = from.toDouble()
        var step = WatchBatteryCycle.step(null, from, charging = false, now = now)
        var looks = 1
        while (true) {
            if (step.tell?.low == true) return Run(looks, exact.toInt())
            val wait = step.nextLookMs ?: return Run(looks, null)
            repeat((wait / minute).toInt()) { exact -= percentPerHour(now) / 60; now += minute }
            if (exact <= 0) return Run(looks, null)
            step = WatchBatteryCycle.step(step.state, exact.toInt(), charging = false, now = now)
            looks++
        }
    }

    @Test
    fun aNormalDayNeedsFewLooksAndIsNoticedInTime() {
        listOf(2.5, 3.5, 5.0).forEach { rate ->
            val run = drain({ rate })
            assertTrue("$rate per hour took ${run.looks} looks", run.looks <= 12)
            assertTrue("$rate per hour noticed at ${run.alertedAt}", run.alertedAt in 13..15)
        }
    }

    @Test
    fun aFastDrainIsNoticedBeforeTheWatchIsEmpty() {
        listOf(10.0, 18.0, 25.0).forEach { rate ->
            val alertedAt = drain({ rate }).alertedAt
            assertTrue("$rate per hour noticed at $alertedAt", alertedAt != null && alertedAt >= 5)
        }
    }

    @Test
    fun oneAlertPerDischargeAndNoLookAfterIt() {
        val low = WatchBatteryCycle.step(null, 15, charging = false, now = 5 * hour)
        assertTrue(low.tell!!.low)
        assertEquals(15, low.tell!!.level)
        assertNull(low.nextLookMs)
        val later = WatchBatteryCycle.step(low.state, 9, charging = false, now = 6 * hour)
        assertNull(later.tell)
        assertNull(later.nextLookMs)
    }

    @Test
    fun chargingTakesTheAlertBackOnceAndPlansNothing() {
        val low = WatchBatteryCycle.step(null, 14, charging = false, now = hour)
        val charging = WatchBatteryCycle.step(low.state, 14, charging = true, now = 2 * hour)
        assertEquals(false, charging.tell?.low)
        assertNull(charging.nextLookMs)
        assertNull(WatchBatteryCycle.step(charging.state, 40, charging = true, now = 3 * hour).tell)
    }

    @Test
    fun aShortChargeThatStaysLowDoesNotAlertAgain() {
        val low = WatchBatteryCycle.step(null, 14, charging = false, now = hour)
        val charging = WatchBatteryCycle.step(low.state, 14, charging = true, now = 2 * hour)
        assertNull(WatchBatteryCycle.step(charging.state, 15, charging = false, now = 2 * hour + minute).tell)
    }

    @Test
    fun theNextDischargeAlertsUnderANewNumber() {
        val first = WatchBatteryCycle.step(null, 14, charging = false, now = hour)
        val charged = WatchBatteryCycle.step(first.state, 90, charging = true, now = 3 * hour)
        val second = WatchBatteryCycle.step(charged.state, 15, charging = false, now = 30 * hour)
        assertTrue(second.tell!!.low)
        assertTrue(second.tell!!.cycle != first.tell!!.cycle)
    }

    @Test
    fun aWatchChargedWhileSwitchedOffTakesItsAlertBackAtTheNextStart() {
        val low = WatchBatteryCycle.step(null, 12, charging = false, now = hour)
        val started = WatchBatteryCycle.step(low.state, 100, charging = false, now = 4 * hour)
        assertEquals(false, started.tell?.low)
        assertTrue(started.nextLookMs != null)
    }

    @Test
    fun anUnknownLevelNeverAlerts() {
        val step = WatchBatteryCycle.step(null, null, charging = false, now = hour)
        assertNull(step.tell)
        assertTrue(step.nextLookMs != null)
    }
}
