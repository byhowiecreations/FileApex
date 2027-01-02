package com.fileapex.ui.notes

import com.fileapex.data.note.NoteRecord

/** What a post says: the caption shown in the bubble, its attachment, and the text a copy action takes. */
internal class NoteBubbleText private constructor(
    val caption: String?,
    val attachmentName: String?,
    val copyable: String
) {
    val hasCopyable: Boolean get() = copyable.isNotBlank()

    companion object {
        fun of(item: NoteRecord): NoteBubbleText {
            val isSet = item.setFiles.isNotEmpty()
            val attachmentName = item.attachmentFileName?.ifBlank { null }
            val caption = item.content.trim().takeIf { text ->
                text.isNotEmpty() && text != attachmentName && !text.startsWith("[Synced note from Drive:")
            }
            return NoteBubbleText(caption, attachmentName, if (isSet) caption.orEmpty() else caption ?: attachmentName ?: item.content.trim())
        }
    }
}
