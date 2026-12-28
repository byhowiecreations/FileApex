package com.fileapex.data.bulletin

import com.fileapex.platform.PhotosAssets
import com.fileapex.platform.textContainsWebUrl
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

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
    PhotosAssets.at(attachmentPath)?.let { ingestPhotosItem(it, content, assignedNoteId) } ?: run {
        val display = attachmentFileName ?: attachmentPath.substringAfterLast('/').substringAfterLast('\\')
        val size = SystemFileSystem.metadataOrNull(Path(attachmentPath))?.size ?: error("Attachment file not found")
        ingestLocalFile(attachmentPath, display, size, content, assignedNoteId)
    }
}
