package com.fileapex.data.bulletin

import com.fileapex.data.note.files
import com.fileapex.presentation.BulletinFilter
import com.fileapex.presentation.BulletinSearchPolicy
import com.fileapex.presentation.NotesListRow
import com.fileapex.presentation.NotesNewDivider
import com.fileapex.ui.notes.NoteBubbleText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Files posted together are separate posts underneath and one row everywhere they are shown or counted. */
class BulletinFileSetsTest {
    private val json = BulletinFileContent.json

    private fun meta(name: String = "a.jpg", setId: String? = null, index: Int? = null, count: Int? = null) =
        BulletinFileMetadata(name, 3L, "abc", "mac", setId = setId, setIndex = index, setCount = count)

    private fun post(
        setId: String?, index: Int, count: Int = 3, from: String = "mac", name: String = "p$index.jpg",
        caption: String = "", stamp: Long = 200, deleted: Boolean = false, pinned: Boolean = false
    ): MessageEntity {
        val body = json.encodeToString(BulletinFileMetadata.serializer(), meta(name, setId, index.takeIf { setId != null }, count.takeIf { setId != null }))
        return MessageEntity(
            id = setId?.let { "$from-" + BulletinFileSets.memberId(it, index) } ?: name, originDeviceId = from, senderName = "Name $from",
            content = if (caption.isEmpty()) body else "$caption\n$body", contentType = BulletinContentType.IMAGE_PREVIEW,
            timestamp = 1000L + index, isDeleted = deleted, isPinned = pinned, updatedAt = stamp
        )
    }

    private fun rows(vararg posts: MessageEntity) = BulletinFileSets.rows(posts.map { it.toNoteRecord() })

    @Test
    fun aSingleFileIsWrittenExactlyAsBefore() {
        val body = json.encodeToString(BulletinFileMetadata.serializer(), meta())
        assertEquals(
            """{"fileName":"a.jpg","sizeBytes":3,"sha256":"abc","originNode":"mac","localPath":null,"driveFileId":null,"previewBase64":null}""",
            body
        )
        assertNull(BulletinFileSets.of(meta()))
    }

    @Test
    fun theSetIsPartOfWhatTheAuthorSigned() {
        fun item(index: Int) = BulletinSyncItem(
            BulletinPayloadType.MESSAGE, "m",
            json.encodeToString(
                BulletinMessagePayload.serializer(),
                BulletinMessagePayload("m", "mac", "Mac", json.encodeToString(BulletinFileMetadata.serializer(), meta(setId = "s", index = index, count = 3)), 3, 1)
            )
        )
        assertFalse(BulletinItemSigning.canonical(item(0), json)!!.contentEquals(BulletinItemSigning.canonical(item(1), json)!!))
    }

    @Test
    fun aSetFromAPeerThatMakesNoSenseIsNoSet() {
        assertNull(BulletinFileSets.of(meta(setId = "s", index = 3, count = 3)))
        assertNull(BulletinFileSets.of(meta(setId = "s", index = -1, count = 3)))
        assertNull(BulletinFileSets.of(meta(setId = "s", index = 0, count = 1)))
        assertNull(BulletinFileSets.of(meta(setId = "s", index = 0, count = BulletinFileSets.MAX_FILES + 1)))
        assertNull(BulletinFileSets.of(meta(setId = " ", index = 0, count = 3)))
        assertNull(BulletinFileSets.of(meta(setId = "s".repeat(200), index = 0, count = 3)))
        assertNull(BulletinFileSets.of(meta(setId = "s", index = 0)))
        assertEquals(BulletinFileSet("s", 2, 3), BulletinFileSets.of(meta(setId = "s", index = 2, count = 3)))
    }

    @Test
    fun filesPostedTogetherAreOneRowInTheirOrder() {
        val rows = rows(post(null, 0, name = "before.jpg"), post("s", 2), post("s", 0, caption = "Trip"), post("s", 1), post(null, 9, name = "after.jpg"))
        assertEquals(3, rows.size)
        val set = rows[1]
        assertEquals(listOf("p0.jpg", "p1.jpg", "p2.jpg"), set.files.map { it.attachmentFileName })
        assertEquals("mac-" + BulletinFileSets.memberId("s", 0), set.noteId)
        assertEquals("Trip", set.content)
        assertTrue(rows[0].setFiles.isEmpty())
        assertEquals(listOf("before.jpg"), rows[0].files.map { it.attachmentFileName })
    }

    @Test
    fun aSetStillArrivingShowsWhatIsThereAndOneFileAloneLooksLikeAnyPost() {
        assertEquals(2, rows(post("s", 1), post("s", 2)).single().files.size)
        assertTrue(rows(post("s", 1)).single().setFiles.isEmpty())
    }

    @Test
    fun aCaptionIsFoundEvenWhenTheFirstFileIsMissing() {
        assertEquals("Trip", rows(post("s", 1), post("s", 2, caption = "Trip")).single().content)
    }

    @Test
    fun anotherDeviceCannotAddAFileToASet() {
        val rows = rows(post("s", 0), post("s", 1), post("s", 2, from = "phone"))
        assertEquals(listOf(2, 1), rows.map { it.files.size })
    }

    @Test
    fun aRowIsLockedWhenAnyOfItsFilesIs() {
        assertTrue(rows(post("s", 0), post("s", 1, pinned = true)).single().attachmentPinned)
        assertFalse(rows(post("s", 0), post("s", 1)).single().attachmentPinned)
    }

    @Test
    fun aSetCountsAsOneUnreadPost() {
        val posts = listOf(post("s", 0), post("s", 1), post("s", 2), post(null, 5, name = "alone.jpg"))
        assertEquals(2, BulletinUnread.count(posts, selfId = "me", seenAt = 100))
        assertEquals("the desktop takes a notice away by the id of the post that made it", 4, BulletinUnread.unreadIds(posts, "me", 100).size)
    }

    @Test
    fun theUnreadRowIsNamedByItsFirstFileEvenWhenOnlyALaterOneIsNew() {
        val posts = listOf(post("s", 0, stamp = 50), post("s", 1, stamp = 50), post("s", 2, stamp = 200))
        assertEquals(setOf(rows(*posts.toTypedArray()).single().noteId), BulletinUnread.unreadRowIds(posts, "me", 100))
    }

    @Test
    fun theNewLineFindsARowByAnyOfItsFiles() {
        val set = rows(post("s", 0), post("s", 1), post("s", 2)).single()
        val list = listOf<NotesListRow>(NotesListRow.Bubble(set), NotesListRow.DayHeader("d", "d"))
        val out = NotesNewDivider.insert(list, setOf(set.files[2].noteId))
        assertEquals(NotesListRow.NewDivider, out[1])
    }

    @Test
    fun filtersAndSearchFindASetByAnyOfItsFiles() {
        val set = rows(post("s", 0, name = "boat.jpg"), post("s", 1, name = "ticket.pdf"), post("s", 2, name = "tool.zip"))
        fun found(filter: BulletinFilter, query: String = "") = BulletinSearchPolicy.filterNotes(set, filter, query).size
        assertEquals(1, found(BulletinFilter.Images))
        assertEquals(1, found(BulletinFilter.Documents))
        assertEquals(1, found(BulletinFilter.Files))
        assertEquals(1, found(BulletinFilter.All, "ticket"))
        assertEquals(0, found(BulletinFilter.All, "nothing"))
    }

    @Test
    fun theLabelSaysPhotosOnlyWhenAllArePhotos() {
        val photos = BulletinFileSets.label(rows(post("s", 0), post("s", 1), post("s", 2)).single())
        val mixed = BulletinFileSets.label(rows(post("s", 0), post("s", 1, name = "a.pdf"), post("s", 2)).single())
        assertTrue(photos, photos.contains("3"))
        assertTrue(mixed, mixed.contains("3"))
        assertNotEquals(photos, mixed)
    }

    @Test
    fun copyingASetCopiesItsCaptionAndNeverAFileName() {
        assertEquals("Trip", NoteBubbleText.of(rows(post("s", 0, caption = "Trip"), post("s", 1)).single()).copyable)
        assertFalse(NoteBubbleText.of(rows(post("s", 0), post("s", 1)).single()).hasCopyable)
    }

    @Test
    fun aSetIsAnnouncedOnceHoweverItArrives() {
        val notices = BulletinSetNotices(startedAt = 1000)
        assertTrue(notices.first("k", storedAt = listOf(1001)))
        assertFalse(notices.first("k", storedAt = listOf(1001, 1002)))
        assertTrue(notices.first("other", storedAt = listOf(1003)))
    }

    @Test
    fun theRestOfASetThatBeganBeforeARestartStaysSilent() {
        assertFalse(BulletinSetNotices(startedAt = 1000).first("k", storedAt = listOf(900, 1001)))
    }

    @Test
    fun theFilesOfARowIncludeThoseThatHaveNotArrived() {
        val present = listOf(post("s", 0), post("s", 2))
        assertEquals(
            listOf(present[0].id, present[1].id) + listOf(0, 1, 2).map { BulletinFileSets.memberId("s", it) },
            BulletinFileSets.idsToDelete(present[0].id, present)
        )
        assertEquals(listOf("alone.jpg"), BulletinFileSets.idsToDelete("alone.jpg", listOf(post(null, 0, name = "alone.jpg"))))
        assertEquals(listOf("gone"), BulletinFileSets.idsToDelete("gone", present))
    }

    @Test
    fun deletingASetNeverTouchesAPostThatOnlyHasAMatchingId() {
        val set = listOf(post("s", 0), post("s", 2))
        val other = post(null, 0, from = "phone", name = BulletinFileSets.memberId("s", 1))
        assertFalse(other.id in BulletinFileSets.idsToDelete(set[0].id, set + other))
    }
}
