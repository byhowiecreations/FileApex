package com.fileapex.data.bulletin

import com.fileapex.data.settings.BulletinSettings

/**
 * A stored value that cannot be opened reads as empty text. A post with neither sender nor text, or a line without text,
 * is such a value and nothing a person wrote: it is not sent and not taken in.
 */
internal fun MessageEntity.isBlankRow(): Boolean = senderName.isEmpty() && content.isEmpty()

/** A removed line needs no text; its removal still counts. */
internal fun ChecklistItemEntity.isBlankRow(): Boolean = text.isEmpty() && !deleted

internal object BulletinRefetch {
    /** Older than any deletion record, so a peer answers with its whole board, and not zero, which would mean a new device. */
    private const val EVERYTHING = 1L

    /** Asks every known device for its whole board again while a post here is blank. True when it did. */
    suspend fun whenPostsAreBlank(messages: MessageDao, settings: BulletinSettings): Boolean {
        val blank = messages.getActiveOnce().count { it.isBlankRow() }
        if (blank == 0) return false
        println("BulletinRefetch: $blank blank posts, asking the other devices again")
        settings.restartDeltaCursorsAt(EVERYTHING)
        return true
    }
}
