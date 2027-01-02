package com.fileapex.presentation

import com.fileapex.data.bulletin.BulletinContentType
import com.fileapex.data.note.NoteRecord
import com.fileapex.data.note.files
import com.fileapex.platform.isWebUrl
import com.fileapex.platform.textContainsWebUrl

/** Filtering and keyword matching helpers for the Bulletin Board feed. */
object BulletinSearchPolicy {
    fun shouldShowSearchField(searchOpen: Boolean): Boolean = searchOpen

    fun shouldShowActiveQueryChip(searchOpen: Boolean, query: String): Boolean =
        !searchOpen && query.isNotBlank()

    /** Returns true when [note] matches [query] across body text, attachments, device name, or checklist lines. */
    fun matches(note: NoteRecord, query: String): Boolean = matches(note, SearchQuery.parse(query))

    private fun matches(note: NoteRecord, query: SearchQuery): Boolean = query.isEmpty || note.files.any { file ->
        query.matches(
            texts = listOfNotNull(note.content, file.attachmentFileName, note.sourceDeviceName) + note.checklist.map { it.text },
            fileName = file.attachmentFileName,
            sizeBytes = file.attachmentSizeBytes.takeIf { file.attachmentFileName != null }
        )
    }

    /** Applies the active [BulletinFilter] category and optional text [query] together. */
    fun filterNotes(
        notes: List<NoteRecord>,
        filter: BulletinFilter,
        query: String
    ): List<NoteRecord> {
        val byCategory = when (filter) {
            BulletinFilter.All -> notes
            BulletinFilter.Links -> notes.filter { isWebUrl(it.content) || textContainsWebUrl(it.content) }
            BulletinFilter.Images -> notes.filter { note -> note.files.any { isBulletinImage(it.attachmentFileName) } }
            BulletinFilter.Documents -> notes.filter { note -> note.files.any { isBulletinDoc(it.attachmentFileName) } }
            BulletinFilter.Snippets -> notes.filter { isBulletinSnippet(it) }
            BulletinFilter.Files -> notes.filter { note -> note.files.any { isBulletinOtherFile(it.attachmentFileName) } }
            BulletinFilter.Pinned -> notes.filter { it.attachmentPinned }
            BulletinFilter.Todo -> notes.filter { it.contentType == BulletinContentType.CHECKLIST }
            is BulletinFilter.Tag -> {
                val target = filter.tag.lowercase()
                notes.filter { target in extractBulletinHashtags(it.content) }
            }
        }
        val wanted = SearchQuery.parse(query)
        return if (wanted.isEmpty) byCategory else byCategory.filter { matches(it, wanted) }
    }
}
