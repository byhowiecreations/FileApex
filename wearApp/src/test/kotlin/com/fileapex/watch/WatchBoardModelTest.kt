package com.fileapex.watch

import com.fileapex.wear.link.WatchAnswer
import com.fileapex.wear.link.WatchBoard
import com.fileapex.wear.link.WatchCheck
import com.fileapex.wear.link.WatchCheckLine
import com.fileapex.wear.link.WatchDevice
import com.fileapex.wear.link.WatchNote
import com.fileapex.wear.link.WatchPost
import com.fileapex.wear.link.WearLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBoardModelTest {
    private var board = WatchBoard(
        listOf(WatchPost("p1", "Mac", "Groceries", 1, checklist = listOf(WatchCheckLine("i1", "milk", false)))),
        listOf(WatchDevice("d1", "Tablet", true))
    )
    private var inReach = true
    private var accepts = true
    private val notes = mutableListOf<WatchNote>()
    private val checks = mutableListOf<WatchCheck>()
    private var ids = 0
    private val model = WatchBoardModel(
        phone = { path, body ->
            when {
                !inReach -> null
                path == WearLink.BOARD -> WearLink.encode(WatchBoard.serializer(), board)
                path == WearLink.NOTE -> answer { notes += WearLink.decode(WatchNote.serializer(), body)!! }
                path == WearLink.CHECK -> answer { checks += WearLink.decode(WatchCheck.serializer(), body)!! }
                else -> answer {}
            }
        },
        newId = { "id-${++ids}" },
        watchName = { "Pixel Watch" }
    )

    private fun answer(action: () -> Unit): ByteArray {
        if (accepts) action()
        return WearLink.encode(WatchAnswer.serializer(), WatchAnswer(accepts))
    }

    private fun line() = model.state.value.board!!.posts.single().checklist!!.single()

    @Test
    fun thePostsOfThePhoneAreShown() = runBlocking {
        model.refresh()
        assertEquals(listOf("p1"), model.state.value.board!!.posts.map { it.id })
        assertFalse(model.state.value.loading)
        assertFalse(model.state.value.phoneAway)
    }

    @Test
    fun aPhoneOutOfReachIsSaidAndTheLastPostsStay() = runBlocking {
        model.refresh()
        inReach = false
        model.refresh()
        assertTrue(model.state.value.phoneAway)
        assertEquals(1, model.state.value.board!!.posts.size)
        inReach = true
        model.refresh()
        assertFalse(model.state.value.phoneAway)
    }

    @Test
    fun aSentNoteIsPostedAndTheNextOneGetsItsOwnId() = runBlocking {
        assertTrue(model.send("  milk "))
        assertTrue(model.send("eggs"))
        assertEquals(listOf("milk", "eggs"), notes.map { it.text })
        assertEquals(listOf("Pixel Watch", "Pixel Watch"), notes.map { it.name })
        assertNotEquals(notes[0].id, notes[1].id)
        assertNull(model.state.value.unsent)
    }

    @Test
    fun aNoteThatDidNotGetThroughIsKeptAndRetriedUnderTheSameId() = runBlocking {
        inReach = false
        assertFalse(model.send("milk"))
        val kept = model.state.value.unsent!!
        assertEquals("milk", kept.text)
        inReach = true
        assertTrue(model.retry())
        assertEquals(listOf(kept), notes)
        assertNull(model.state.value.unsent)
    }

    @Test
    fun anEmptyNoteIsNotSent() = runBlocking {
        assertFalse(model.send("   "))
        assertTrue(notes.isEmpty())
        assertNull(model.state.value.unsent)
    }

    @Test
    fun aTooLongNoteIsCutToWhatThePhoneAccepts() = runBlocking {
        assertTrue(model.send("x".repeat(WearLink.MAX_NOTE_CHARS + 50)))
        assertEquals(WearLink.MAX_NOTE_CHARS, notes.single().text.length)
    }

    @Test
    fun aTickShowsAtOnceAndReachesThePhone() = runBlocking {
        model.refresh()
        assertTrue(model.check("p1", "i1", true))
        assertTrue(line().done)
        assertEquals(listOf(WatchCheck("i1", true)), checks)
    }

    @Test
    fun aTickThePhoneDidNotTakeIsUndone() = runBlocking {
        model.refresh()
        inReach = false
        assertFalse(model.check("p1", "i1", true))
        assertFalse(line().done)
    }

    @Test
    fun ringingReportsWhatThePhoneSaid() = runBlocking {
        assertTrue(model.ring("d1"))
        accepts = false
        assertFalse(model.ring("d1"))
    }
}
