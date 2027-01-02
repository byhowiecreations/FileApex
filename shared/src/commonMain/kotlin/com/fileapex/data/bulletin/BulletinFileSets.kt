package com.fileapex.data.bulletin

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.note.NoteRecord
import com.fileapex.data.note.files
import com.fileapex.i18n.AppI18n
import com.fileapex.util.TimeUtils
import kotlinx.serialization.Serializable

/** The place of a post's file among the files that were posted together with it. */
@Serializable
data class BulletinFileSet(val id: String, val index: Int, val count: Int)

/** A file to put on the board. */
data class BulletinPostFile(val path: String, val fileName: String)

/**
 * Files posted together are one post each, tied by a set, and one row everywhere they are shown or counted. Only the
 * author of a set can add to it: the set is part of what the author signs, and posts of another device never join it.
 */
object BulletinFileSets {
    const val MAX_FILES = 50
    private const val MAX_ID_CHARS = 64

    fun of(meta: BulletinFileMetadata): BulletinFileSet? {
        val id = meta.setId?.takeIf { it.isNotBlank() && it.length <= MAX_ID_CHARS } ?: return null
        val count = meta.setCount?.takeIf { it in 2..MAX_FILES } ?: return null
        val index = meta.setIndex?.takeIf { it in 0 until count } ?: return null
        return BulletinFileSet(id, index, count)
    }

    /** The id of a file's post follows from its set, so a set can be deleted before all of it has arrived. */
    fun memberId(setId: String, index: Int): String = "$setId-$index"

    fun key(note: NoteRecord): String? = note.fileSet?.let { key(note.sourceDeviceId, it) }

    fun key(message: MessageEntity): String? = setIn(message)?.let { key(message.originDeviceId, it) }

    private fun key(author: String, set: BulletinFileSet) = "$author|${set.id}"

    private fun setIn(message: MessageEntity): BulletinFileSet? {
        // Cheap first look: a picture's metadata carries a preview of up to 64 KB.
        if (!BulletinFileContent.isFile(message.contentType) || !message.content.contains("\"setId\"")) return null
        return BulletinFileContent.decode(message.content)?.let(::of)
    }

    /** One record per row, in the order of [notes]: the first file of a set stands for the row and carries all of them. */
    fun rows(notes: List<NoteRecord>): List<NoteRecord> {
        val bySet = notes.filter { it.fileSet != null }.groupBy { key(it) }.filterValues { it.size > 1 }
        if (bySet.isEmpty()) return notes
        val shown = mutableSetOf<String>()
        return notes.mapNotNull { note ->
            val key = key(note)
            val members = bySet[key]?.sortedWith(compareBy({ it.fileSet?.index }, { it.noteId })) ?: return@mapNotNull note
            if (!shown.add(key.orEmpty())) return@mapNotNull null
            members.first().copy(
                content = members.firstOrNull { it.content.isNotBlank() }?.content.orEmpty(),
                attachmentPinned = members.any { it.attachmentPinned },
                setFiles = members
            )
        }
    }

    /** The id of the row each post is shown in. */
    fun rowIds(messages: List<MessageEntity>): Map<String, String> {
        val sets = messages.mapNotNull { message -> setIn(message)?.let { message to it } }
        val first = sets.groupBy { (message, set) -> key(message.originDeviceId, set) }
            .mapValues { (_, members) -> members.minWith(compareBy({ it.second.index }, { it.first.id })).first.id }
        return messages.associate { it.id to it.id } + sets.associate { (message, set) -> message.id to first.getValue(key(message.originDeviceId, set)) }
    }

    /** The posts of this device's copy of the board that belong to the same row as [id]. */
    fun membersOf(id: String, messages: List<MessageEntity>): List<MessageEntity> {
        val post = messages.firstOrNull { it.id == id } ?: return emptyList()
        val key = key(post) ?: return listOf(post)
        return messages.filter { key(it) == key }
    }

    /** Every post to delete with [id], including files of its set that have not arrived here yet. */
    fun idsToDelete(id: String, messages: List<MessageEntity>): List<String> {
        val members = membersOf(id, messages).map { it.id }.ifEmpty { return listOf(id) }
        val set = messages.first { it.id == id }.let(::setIn) ?: return members
        val others = messages.map { it.id }.toSet() - members.toSet()
        return (members + (0 until set.count).map { memberId(set.id, it) }.filter { it !in others }).distinct()
    }

    fun label(row: NoteRecord): String = label(row.files.map { it.attachmentFileName }, row.files.size)

    /** What a notice says while files may still be on their way: how many were posted, called photos once all are known. */
    fun announcedLabel(row: NoteRecord): String {
        val count = row.files.first().fileSet?.count ?: row.files.size
        return label(row.files.map { it.attachmentFileName }.takeIf { it.size == count }.orEmpty(), count)
    }

    fun label(fileNames: List<String?>, count: Int): String {
        val photos = fileNames.isNotEmpty() && fileNames.all(::notesAttachmentIsImage)
        return AppI18n.plural(if (photos) "bulletin_set_photos" else "bulletin_set_files", count, count.toString())
    }
}

/** One notice per set, also when its posts arrive one by one or the app restarts in between. */
internal class BulletinSetNotices(private val startedAt: Long = TimeUtils.now()) {
    private val lock = Lock()
    private val announced = mutableSetOf<String>()

    /** True for the first post of the set [key]; [storedAt] is when each of its posts here was stored. */
    fun first(key: String, storedAt: List<Long>): Boolean =
        lock.withLock { announced.add(key) } && storedAt.none { it < startedAt }
}
