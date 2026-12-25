package com.fileapex.platform

import org.junit.Assert.*
import org.junit.Test

class MacNotificationSinkTest {
    private class Native : MacNotificationNative {
        lateinit var click: MacNotificationCallback
        var posted = ""
        var removed = ""
        var kept = -1
        var status = 0
        override fun fileapex_notifications_install(callback: MacNotificationCallback): Int { click = callback; return 1 }
        override fun fileapex_notifications_permission() = Unit
        override fun fileapex_notifications_status() = status
        override fun fileapex_notifications_post(id: String, title: String, body: String, keep: Int) { posted = id; kept = keep }
        override fun fileapex_notifications_remove(id: String) { removed = id }
    }

    @Test fun nativeClicksAreOneShotAndResolvedIdsAreInert() {
        val native = Native()
        var opened = 0
        val sink = MacNotificationSink(native)
        sink.post("offer:a", "Alex", "file.txt", keep = false) { opened++ }
        val first = native.posted
        assertFalse(first.contains("offer:a"))
        native.click.invoke(first)
        native.click.invoke(first)
        assertEquals(1, opened)
        sink.post("offer:b", "Alex", "file.txt", keep = false) { opened++ }
        val second = native.posted
        sink.remove("offer:b")
        assertEquals(second, native.removed)
        native.click.invoke(second)
        assertEquals(1, opened)
    }

    @Test fun onlyAKeptNotificationIsAskedToStay() {
        val native = Native()
        val sink = MacNotificationSink(native)
        sink.post("offer:a", "Alex", "file.txt", keep = false) {}
        assertEquals(0, native.kept)
        sink.post("note:a", "Alex", "Hello", keep = true) {}
        assertEquals(1, native.kept)
    }

    @Test fun onlyARefusalCountsAsBlocked() {
        val native = Native()
        val sink = MacNotificationSink(native)
        assertFalse(sink.isBlocked())
        native.status = MacNotificationSink.STATUS_ALLOWED
        assertFalse(sink.isBlocked())
        native.status = MacNotificationSink.STATUS_BLOCKED
        assertTrue(sink.isBlocked())
    }
}
