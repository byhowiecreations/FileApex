package com.fileapex.domain.transfer

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class IdleTimerHoldTest {
    private val states = mutableListOf<Boolean>()
    private fun hold(safetyMs: Long = 3_600_000L) = IdleTimerHold(safetyMs) { states += it }

    @Test fun theScreenStaysAwakeFromTheFirstTransferUntilTheLastOneEnds() {
        val hold = hold()
        hold.acquire(); hold.acquire()
        hold.release()
        assertEquals(listOf(true), states)
        hold.release()
        assertEquals(listOf(true, false), states)
    }

    @Test fun releasingMoreOftenThanAcquiringNeverGoesNegative() {
        val hold = hold()
        hold.release(); hold.release()
        hold.acquire()
        assertEquals(listOf(true), states)
        hold.release()
        assertEquals(listOf(true, false), states)
    }

    @Test fun releaseAllDropsEveryHoldAtOnce() {
        val hold = hold()
        hold.acquire(); hold.acquire(); hold.acquire()
        hold.releaseAll()
        assertEquals(listOf(true, false), states)
    }

    @Test fun aHoldThatIsNeverReleasedEndsOnItsOwnSoTheScreenCanSleep() = runBlocking {
        val hold = hold(safetyMs = 50)
        hold.acquire()
        withTimeout(5_000) { while (states.lastOrNull() != false) delay(10) }
        assertEquals(listOf(true, false), states)
    }
}
