package com.fileapex.ui.notes

import com.fileapex.data.note.NoteRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteBubbleTextTest {
    private fun note(content: String, attachment: String? = null) = NoteRecord(
        noteId = "n", sourceDeviceId = "d", sourceDeviceName = "Mac", content = content,
        epochMs = 1L, attachmentFileName = attachment
    )

    @Test
    fun aPlainPostIsItsOwnCaptionAndCopyText() {
        val text = NoteBubbleText.of(note("  hello  "))
        assertEquals("hello", text.caption)
        assertEquals("hello", text.copyable)
        assertTrue(text.hasCopyable)
    }

    @Test
    fun aCaptionEqualToTheFileNameIsNotShownTwice() {
        val text = NoteBubbleText.of(note("report.pdf", attachment = "report.pdf"))
        assertNull(text.caption)
        assertEquals("report.pdf", text.attachmentName)
        assertEquals("report.pdf", text.copyable)
    }

    @Test
    fun aCaptionOnAnAttachmentWinsForCopying() {
        val text = NoteBubbleText.of(note("see this", attachment = "report.pdf"))
        assertEquals("see this", text.caption)
        assertEquals("see this", text.copyable)
    }

    @Test
    fun theDriveSyncPlaceholderIsNotACaption() {
        val text = NoteBubbleText.of(note("[Synced note from Drive: abc]"))
        assertNull(text.caption)
        assertEquals("[Synced note from Drive: abc]", text.copyable)
    }

    @Test
    fun aBlankAttachmentNameCountsAsNoAttachment() {
        val text = NoteBubbleText.of(note("", attachment = "  "))
        assertNull(text.attachmentName)
        assertFalse(text.hasCopyable)
    }
}
