package com.fileapex.domain.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/** Text seen on screen stands in for a clip this app may not read, so text from before must never pass for it. */
class ClipboardCopyMemoryTest {
    private val memory = ClipboardCopyMemory()

    @Test
    fun theSelectionIsUsedOnce() {
        memory.selected("com.notes", "picked words")
        assertEquals("picked words", memory.selection(setOf("com.notes"), nowMs = 60_000L))
        memory.published()
        assertNull(memory.selection(setOf("com.notes"), nowMs = 60_001L))
        assertNull(memory.typed(setOf("com.notes")))
    }

    @Test
    fun textFromAnotherAppIsNotTheCopy() {
        memory.selected("com.notes", "picked words")
        memory.typed("com.notes", "a draft")
        assertNull(memory.selection(setOf("com.gallery"), nowMs = 10L))
        assertNull(memory.typed(setOf("com.gallery")))
    }

    @Test
    fun aCopyEndsTheSelectionBeforeItIsReported() {
        memory.selected("com.notes", "picked words")
        memory.selectionEnded(nowMs = 2_000L)
        assertEquals("picked words", memory.selection(setOf("com.notes"), nowMs = 2_300L))
        assertNull(memory.selection(setOf("com.notes"), nowMs = 2_000L + ClipboardCopyMemory.ENDED_SELECTION_MS + 1))
    }

    @Test
    fun anUnknownAppTakesTheSelectionButNotTypedText() {
        memory.selected("com.notes", "picked words")
        memory.typed("com.notes", "a draft")
        assertEquals("picked words", memory.selection(emptySet(), nowMs = 10L))
        assertNull(memory.typed(emptySet()))
    }

    @Test
    fun aCopyImageButtonIsKnownInEveryLanguageOfTheApp() {
        listOf("Copy image", "COPY IMAGE", "Copy photo", "Copiar imagen", "复制图片").forEach { assertTrue(it, ClipboardCopySignals.isCopyImageLabel(it)) }
        listOf("Copy", "Copy link", "Copiar", "复制", null).forEach { assertFalse("$it", ClipboardCopySignals.isCopyImageLabel(it)) }
    }

    @Test
    fun onlyARealRangeIsASelection() {
        assertEquals("world", ClipboardCopySignals.selectedRange("hello world", null, 6, 11, -1, -1))
        assertEquals("hello", ClipboardCopySignals.selectedRange("hello world", null, 3, 3, 0, 5))
        assertNull(ClipboardCopySignals.selectedRange("hello world", listOf("hello world"), 11, 11, 11, 11))
    }
}
