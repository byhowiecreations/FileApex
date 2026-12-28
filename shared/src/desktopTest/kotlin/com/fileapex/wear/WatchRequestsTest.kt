package com.fileapex.wear

import com.fileapex.data.bulletin.BulletinContentType
import com.fileapex.data.note.NoteChecklistItem
import com.fileapex.data.note.NoteRecord
import com.fileapex.wear.link.WatchAnswer
import com.fileapex.wear.link.WatchBoard
import com.fileapex.wear.link.WatchCheck
import com.fileapex.wear.link.WatchDevice
import com.fileapex.wear.link.WatchNote
import com.fileapex.wear.link.WatchRing
import com.fileapex.wear.link.WatchUnread
import com.fileapex.wear.link.WearLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WatchRequestsTest {
    private var notes = listOf(note("a", 1), note("b", 2))
    private var unread = setOf("b")
    private val log = mutableListOf<String>()
    private var failWith: Throwable? = null
    private val requests = WatchRequests(
        object : WatchRequests.Board {
            override suspend fun notes() = this@WatchRequestsTest.notes
            override suspend fun unreadIds() = unread
            override suspend fun markSeen() { log += "seen" }
            override suspend fun ringable() = listOf(WatchDevice("d1", "Tablet", online = true))
            override suspend fun post(id: String, text: String, watch: String?) { failWith?.let { throw it }; log += "post $id $text" + watch?.let { " from $it" }.orEmpty() }
            override suspend fun check(itemId: String, done: Boolean) { log += "check $itemId $done" }
            override suspend fun ring(deviceId: String): Boolean { log += "ring $deviceId"; return true }
        }
    )

    private fun note(id: String, at: Long, text: String = "text $id", type: Int = BulletinContentType.TEXT, items: List<NoteChecklistItem> = emptyList()) =
        NoteRecord(noteId = id, sourceDeviceId = "x", sourceDeviceName = "Mac", content = text, epochMs = at, isMine = false, contentType = type, checklist = items)

    private fun ask(path: String, body: ByteArray = ByteArray(0)): ByteArray? = runBlocking { requests.answer(path, body) }
    private fun board() = WearLink.decode(WatchBoard.serializer(), ask(WearLink.BOARD))!!
    private fun ok(bytes: ByteArray?) = WearLink.decode(WatchAnswer.serializer(), bytes)!!.ok

    @Test
    fun theBoardIsNewestFirstMarksUnreadAndCountsAsRead() {
        val board = board()
        assertEquals(listOf("b", "a"), board.posts.map { it.id })
        assertEquals(listOf(true, false), board.posts.map { it.unread })
        assertEquals("Mac", board.posts.first().author)
        assertEquals(listOf("Tablet"), board.devices.map { it.name })
        assertEquals(listOf("seen"), log)
    }

    @Test
    fun theTileAsksForTheCountWithoutMarkingAnythingRead() {
        assertEquals(1, WearLink.decode(WatchUnread.serializer(), ask(WearLink.UNREAD))!!.count)
        assertTrue(log.isEmpty())
    }

    @Test
    fun aChecklistCarriesItsLines() {
        notes = listOf(note("l", 3, "Groceries\nmore", BulletinContentType.CHECKLIST, listOf(NoteChecklistItem("i1", "milk", true))))
        val post = board().posts.single()
        assertEquals("milk" to true, post.checklist!!.single().let { it.text to it.done })
    }

    @Test
    fun aPostWithOnlyAFileShowsTheFileName() {
        notes = listOf(note("f", 3, "").copy(attachmentFileName = "plan.pdf"))
        assertEquals("plan.pdf", board().posts.single().text)
    }

    @Test
    fun aHugeBoardStillFitsInOneMessage() {
        val lines = List(100) { NoteChecklistItem("i$it", "\u6c49".repeat(200), false) }
        notes = List(300) { note("n$it", it.toLong(), "\u6c49".repeat(5_000), BulletinContentType.CHECKLIST, lines) }
        val bytes = ask(WearLink.BOARD)!!
        assertTrue("${bytes.size}", bytes.size <= WearLink.MAX_BYTES)
        assertEquals("n299", WearLink.decode(WatchBoard.serializer(), bytes)!!.posts.first().id)
    }

    @Test
    fun aNoteIsPostedUnderTheIdTheWatchMade() {
        assertTrue(ok(ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), WatchNote("msg-1-2", "  buy milk ")))))
        assertEquals(listOf("post msg-1-2 buy milk"), log)
    }

    @Test
    fun aNoteSaysWhichWatchItCameFrom() {
        val named = WatchNote("watch-1-2", "buy milk", " Pixel\nWatch ")
        assertTrue(ok(ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), named))))
        assertTrue(ok(ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), WatchNote("watch-1-3", "eggs")))))
        assertEquals(listOf("post watch-1-2 buy milk from Pixel Watch", "post watch-1-3 eggs from Watch"), log)
    }

    @Test
    fun brokenOrOutsizedRequestsAreRefused() {
        assertFalse(ok(ask(WearLink.NOTE, "nonsense".encodeToByteArray())))
        assertFalse(ok(ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), WatchNote("msg-1-2", "  ")))))
        assertFalse(ok(ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), WatchNote("../x", "hi")))))
        assertFalse(ok(ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), WatchNote("msg-1-2", "x".repeat(WearLink.MAX_NOTE_CHARS + 1))))))
        assertFalse(ok(ask(WearLink.NOTE, ByteArray(WearLink.MAX_BYTES + 1))))
        assertNull(ask("/something/else"))
        assertTrue(log.isEmpty())
    }

    @Test
    fun aNoteThatCouldNotBeStoredIsNotReportedAsPosted() {
        failWith = IllegalStateException("disk full")
        assertFalse(ok(ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), WatchNote("msg-1-2", "hi")))))
    }

    @Test
    fun cancellingIsPassedOn() {
        failWith = CancellationException("stop")
        try {
            ask(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), WatchNote("msg-1-2", "hi")))
            fail("cancellation was swallowed")
        } catch (expected: CancellationException) {
            assertEquals("stop", expected.message)
        }
    }

    @Test
    fun onlyAListedDeviceCanBeRung() {
        assertTrue(ok(ask(WearLink.RING, WearLink.encode(WatchRing.serializer(), WatchRing("d1")))))
        assertFalse(ok(ask(WearLink.RING, WearLink.encode(WatchRing.serializer(), WatchRing("computer")))))
        assertEquals(listOf("ring d1"), log)
    }

    @Test
    fun aChecklistLineIsTicked() {
        assertTrue(ok(ask(WearLink.CHECK, WearLink.encode(WatchCheck.serializer(), WatchCheck("i1", true)))))
        assertEquals(listOf("check i1 true"), log)
    }
}
