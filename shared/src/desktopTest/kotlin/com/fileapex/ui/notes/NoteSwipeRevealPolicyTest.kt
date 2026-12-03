package com.fileapex.ui.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteSwipeRevealPolicyTest {
    @Test
    fun copyAddsOneActionToTheTwoAlwaysThere() {
        assertEquals(3, NoteSwipeRevealPolicy.actionCount(hasCopyable = true))
        assertEquals(2, NoteSwipeRevealPolicy.actionCount(hasCopyable = false))
    }

    @Test
    fun draggingNeverGoesPastTheButtonsOrBackPastTheEdge() {
        assertEquals(-100f, NoteSwipeRevealPolicy.dragTo(current = -90f, delta = -30f, actionWidthPx = 100f), 0f)
        assertEquals(0f, NoteSwipeRevealPolicy.dragTo(current = -10f, delta = 30f, actionWidthPx = 100f), 0f)
        assertEquals(-60f, NoteSwipeRevealPolicy.dragTo(current = -50f, delta = -10f, actionWidthPx = 100f), 0f)
    }

    @Test
    fun releasingPastHalfwayOpensTheButtons() {
        assertTrue(NoteSwipeRevealPolicy.opensOnRelease(offset = -51f, actionWidthPx = 100f))
        assertFalse(NoteSwipeRevealPolicy.opensOnRelease(offset = -50f, actionWidthPx = 100f))
        assertFalse(NoteSwipeRevealPolicy.opensOnRelease(offset = 0f, actionWidthPx = 100f))
    }
}
