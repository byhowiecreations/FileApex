package com.fileapex.data.bulletin

import com.fileapex.platform.textContainsWebUrl

/** Stores what the owner composed: an item of the Photos library, a file on disk, or text. */
internal suspend fun BulletinBoardRepository.ingestComposed(
    content: String,
    attachmentPath: String?,
    attachmentFileName: String?,
    assignedNoteId: String?,
    senderName: String? = null
) = if (attachmentPath.isNullOrBlank()) {
    ingestLocalText(content, link = textContainsWebUrl(content), assignedId = assignedNoteId, senderName = senderName)
} else {
    val name = attachmentFileName ?: attachmentPath.substringAfterLast('/').substringAfterLast('\\')
    ingestLocalFiles(listOf(BulletinPostFile(attachmentPath, name)), content, assignedNoteId).single()
}
