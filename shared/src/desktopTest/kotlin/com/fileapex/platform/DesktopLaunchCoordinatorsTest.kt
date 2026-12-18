package com.fileapex.platform

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopLaunchCoordinatorsTest {
    @Test
    fun everyStepRunsOnceNoMatterHowOftenOrFromWhereItIsAsked() {
        val a = AtomicInteger()
        val b = AtomicInteger()
        val coordinators = DesktopLaunchCoordinators(listOf({ a.incrementAndGet() }, { b.incrementAndGet() }))
        val start = CountDownLatch(1)
        val threads = (1..8).map { Thread { start.await(); coordinators.runOnce() }.apply { start() } }
        start.countDown()
        threads.forEach { it.join() }
        coordinators.runOnce()
        assertEquals(1, a.get())
        assertEquals(1, b.get())
    }

    @Test
    fun aStepThatFailsDoesNotStopTheOthers() {
        val ran = mutableListOf<String>()
        val coordinators = DesktopLaunchCoordinators(
            listOf({ ran += "first" }, { throw IllegalStateException("update check failed") }, { ran += "third" })
        )
        coordinators.runOnce()
        assertEquals(listOf("first", "third"), ran)
    }
}
