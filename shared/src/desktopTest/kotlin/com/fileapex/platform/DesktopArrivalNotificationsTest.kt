package com.fileapex.platform

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DesktopArrivalNotificationsTest {
    private class Posted(val title: String, val body: String, val keep: Boolean, val open: () -> Unit)
    private class Sink : DesktopNotificationSink {
        val live = linkedMapOf<String, Posted>()
        override fun post(id: String, title: String, body: String, keep: Boolean, onOpen: () -> Unit) { live[id] = Posted(title, body, keep, onOpen) }
        override fun remove(id: String) { live.remove(id) }
    }

    private val sink = Sink()
    private var inFront = false
    private var boardOn = true
    private var filesOn = true
    private var nowMs = 1_000L
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private val opened = mutableListOf<String>()
    private val notifications = DesktopArrivalNotifications(
        sink = sink,
        inFront = { inFront },
        boardEnabled = { boardOn },
        filesEnabled = { filesOn },
        openNote = { opened += "note $it" },
        openFile = { opened += "file $it" },
        openApp = { opened += "app" },
        schedule = { delayMs, run -> timers += (nowMs + delayMs) to run },
        now = { nowMs }
    )

    private fun passTime(ms: Long) {
        nowMs += ms
        val due = timers.filter { it.first <= nowMs }
        timers.removeAll(due)
        due.forEach { it.second() }
    }

    @Test fun aBoardPostShowsItsTextStaysAndOpensThatPost() {
        notifications.noteReceived("Phone", "Buy milk", "n1")
        val posted = sink.live.values.single()
        assertEquals("Buy milk", posted.body)
        assertTrue(posted.title.contains("Phone"))
        assertTrue(posted.keep)
        posted.open()
        assertEquals(listOf("note n1"), opened)
    }

    @Test fun theBoardSwitchAndAnOpenWindowKeepItQuiet() {
        boardOn = false
        notifications.noteReceived("Phone", "Buy milk", "n1")
        boardOn = true
        inFront = true
        notifications.noteReceived("Phone", "Buy milk", "n2")
        inFront = false
        notifications.noteReceived("Phone", "  ", "n3")
        notifications.noteReceived("Phone", "Buy milk", "")
        assertTrue(sink.live.isEmpty())
    }

    @Test fun deletingAPostTakesOnlyItsNotificationAway() {
        notifications.noteReceived("Phone", "one", "n1")
        notifications.noteReceived("Phone", "two", "n2")
        notifications.notesRemoved(listOf("n1", "unknown"))
        assertEquals(listOf("two"), sink.live.values.map { it.body })
    }

    @Test fun readPostsLoseTheirNotificationOnceTheWindowIsInFront() {
        notifications.noteReceived("Phone", "one", "n1")
        notifications.noteReceived("Phone", "two", "n2")
        notifications.unreadChanged(emptySet())
        assertEquals("the board is open behind another app, nobody read it", 2, sink.live.size)
        inFront = true
        notifications.unreadChanged(setOf("n2"))
        assertEquals(listOf("two"), sink.live.values.map { it.body })
        notifications.unreadChanged(emptySet())
        assertTrue(sink.live.isEmpty())
    }

    @Test fun filesOfOneSendMakeOneNotification() {
        notifications.filesReceived(listOf("a.jpg"), listOf("/in/a.jpg"))
        passTime(500)
        notifications.filesReceived(listOf("b.jpg"), listOf("/in/b.jpg"))
        assertTrue(sink.live.isEmpty())
        passTime(60_000)
        val posted = sink.live.values.single()
        assertEquals("a.jpg, b.jpg", posted.body)
        posted.open()
        assertEquals(listOf("file /in/a.jpg"), opened)
    }

    @Test fun aLongListOfFilesIsCutShort() {
        val names = (1..200).map { "photo-$it.jpg" }
        notifications.filesReceived(names, names.map { "/in/$it" })
        passTime(60_000)
        val posted = sink.live.values.single()
        assertTrue(posted.title.contains("200"))
        assertTrue(posted.body.length < 200)
    }

    @Test fun theFileSwitchAndAnOpenWindowKeepFilesQuiet() {
        filesOn = false
        notifications.filesReceived(listOf("a.jpg"), listOf("/in/a.jpg"))
        passTime(60_000)
        filesOn = true
        notifications.filesReceived(listOf("b.jpg"), listOf("/in/b.jpg"))
        inFront = true
        passTime(60_000)
        assertTrue(sink.live.isEmpty())
    }

    /** Nothing inside the app shows a direct alert, so an open window must not swallow it. */
    @Test fun aDirectAlertAlwaysShows() {
        inFront = true
        notifications.directAlert("Phone", "I am here")
        notifications.directAlert("Phone", " ")
        val posted = sink.live.values.single()
        assertEquals("I am here", posted.body)
        posted.open()
        assertEquals(listOf("app"), opened)
    }

    @Test fun messageTextIsNotPrintedToTheLog() {
        val source = File("src/desktopMain/kotlin/com/fileapex/platform/NoteReceiveNotifier.desktop.kt").readText()
        assertFalse(source.contains("println"))
    }
}
