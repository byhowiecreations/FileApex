package com.fileapex.platform

import org.junit.Assert.*
import org.junit.Test

class ParallelNotificationSinkTest {
    private class Delivery : DesktopNotificationDelivery {
        var title = ""
        var closes = 0
        lateinit var reply: (Boolean) -> Unit
        override fun show(title: String, body: String, done: (Boolean) -> Unit) { this.title = title; reply = done }
        override fun close() { closes++ }
    }

    private val made = mutableListOf<Delivery>()
    private val sink = ParallelNotificationSink { Delivery().also { made += it } }

    @Test fun aSecondMessageDoesNotWaitForTheFirstToBeClosed() {
        sink.post("a", "first", "a", keep = true) {}
        sink.post("b", "second", "b", keep = true) {}
        assertEquals(listOf("first", "second"), made.map { it.title })
    }

    @Test fun removingOneLeavesTheOtherAndALateClickOnItOpensNothing() {
        var first = 0
        var second = 0
        sink.post("a", "first", "a", keep = true) { first++ }
        sink.post("b", "second", "b", keep = true) { second++ }
        sink.remove("a")
        assertEquals(listOf(1, 0), made.map { it.closes })
        made[0].reply(true)
        made[1].reply(true)
        made[1].reply(true)
        assertEquals(0, first)
        assertEquals(1, second)
    }

    @Test fun theNumberOnScreenIsBounded() {
        repeat(20) { sink.post("$it", "$it", "x", keep = true) {} }
        assertEquals(ParallelNotificationSink.MAX_SHOWN, made.count { it.closes == 0 })
        assertEquals(1, made.first().closes)
    }

    @Test fun disposeClosesEverythingAndTakesNothingNew() {
        sink.post("a", "first", "a", keep = true) {}
        sink.dispose()
        sink.post("b", "second", "b", keep = true) {}
        assertEquals(1, made.size)
        assertEquals(1, made.single().closes)
    }
}
