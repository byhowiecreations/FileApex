package com.fileapex.wear

import com.fileapex.data.bulletin.BulletinContentType
import com.fileapex.data.note.NoteNotifyPolicy
import com.fileapex.data.note.NoteRecord
import com.fileapex.util.cancellableCatching
import com.fileapex.wear.link.WatchAnswer
import com.fileapex.wear.link.WatchBoard
import com.fileapex.wear.link.WatchCheck
import com.fileapex.wear.link.WatchCheckLine
import com.fileapex.wear.link.WatchDevice
import com.fileapex.wear.link.WatchNote
import com.fileapex.wear.link.WatchPost
import com.fileapex.wear.link.WatchRing
import com.fileapex.wear.link.WatchUnread
import com.fileapex.wear.link.WearLink

/** Answers what the watch asks. The phone keeps nothing for the watch and does nothing until it is asked. */
class WatchRequests(private val board: Board) {
    interface Board {
        suspend fun notes(): List<NoteRecord>
        suspend fun unreadIds(): Set<String>
        suspend fun markSeen()
        suspend fun ringable(): List<WatchDevice>
        /** [watch] is the name of the watch, null for a note without the mark of a watch post. */
        suspend fun post(id: String, text: String, watch: String?)
        suspend fun check(itemId: String, done: Boolean)
        suspend fun ring(deviceId: String): Boolean
    }

    /** Null for a path this version does not know. */
    suspend fun answer(path: String, body: ByteArray): ByteArray? = when (path) {
        WearLink.BOARD -> board()
        WearLink.UNREAD -> WearLink.encode(WatchUnread.serializer(), WatchUnread(board.unreadIds().size))
        WearLink.NOTE -> confirm("note") {
            val note = WearLink.decode(WatchNote.serializer(), body) ?: return@confirm false
            val text = note.text.trim()
            if (text.isEmpty() || text.length > WearLink.MAX_NOTE_CHARS || !NOTE_ID.matches(note.id)) return@confirm false
            board.post(note.id, text, if (WearLink.isWatchPost(note.id)) WatchNames.clean(note.name) else null)
            true
        }
        WearLink.CHECK -> confirm("check") {
            val change = WearLink.decode(WatchCheck.serializer(), body) ?: return@confirm false
            board.check(change.itemId, change.done)
            true
        }
        WearLink.RING -> confirm("ring") {
            val target = WearLink.decode(WatchRing.serializer(), body)?.deviceId ?: return@confirm false
            board.ringable().any { it.id == target } && board.ring(target)
        }
        else -> null
    }

    private suspend fun confirm(what: String, action: suspend () -> Boolean): ByteArray {
        val done = cancellableCatching("WatchRequests $what") { action() }.getOrDefault(false)
        return WearLink.encode(WatchAnswer.serializer(), WatchAnswer(done))
    }

    private suspend fun board(): ByteArray {
        val unread = board.unreadIds()
        var posts = board.notes().sortedByDescending { it.epochMs }.take(MAX_POSTS).map { it.forWatch(it.noteId in unread) }
        val devices = board.ringable()
        var bytes = WearLink.encode(WatchBoard.serializer(), WatchBoard(posts, devices))
        while (bytes.size > WearLink.MAX_BYTES && posts.size > 1) {
            posts = posts.take(posts.size / 2)
            bytes = WearLink.encode(WatchBoard.serializer(), WatchBoard(posts, devices))
        }
        board.markSeen()
        return bytes
    }

    private fun NoteRecord.forWatch(isUnread: Boolean) = WatchPost(
        id = noteId,
        author = sourceDeviceName.trim().take(MAX_NAME_CHARS),
        text = NoteNotifyPolicy.incomingPreview(content, attachmentFileName).take(MAX_TEXT_CHARS),
        epochMs = epochMs,
        unread = isUnread,
        checklist = if (contentType != BulletinContentType.CHECKLIST) null
        else checklist.take(MAX_LINES).map { WatchCheckLine(it.id, it.text.take(MAX_LINE_CHARS), it.done) }
    )

    private companion object {
        const val MAX_POSTS = 20
        const val MAX_TEXT_CHARS = 500
        const val MAX_LINES = 50
        const val MAX_LINE_CHARS = 120
        const val MAX_NAME_CHARS = 60
        val NOTE_ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}
