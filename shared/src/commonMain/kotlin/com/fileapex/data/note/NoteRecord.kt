package com.fileapex.data.note

import com.fileapex.data.bulletin.BulletinFileSet
import kotlinx.serialization.Serializable

@Serializable
data class NoteRecord(
    val noteId: String,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val content: String,
    val driveFileId: String? = null,
    val checksum: String? = null,
    val epochMs: Long,
    val isMine: Boolean = false,
    val attachmentFileName: String? = null,
    val attachmentSizeBytes: Long = 0L,
    val attachmentPinned: Boolean = false,
    val attachmentLocalPath: String? = null,
    /** Set on this device's own post of an iPhone Photos item: the file is read from the library, never from a path. */
    val attachmentPhotosAssetId: String? = null,
    /** Compressed inline preview for bulletin image messages (not the full file). */
    val attachmentPreviewBase64: String? = null,
    val contentType: Int = 0,
    /** The lines of a checklist post, in order, without the removed ones. */
    val checklist: List<NoteChecklistItem> = emptyList(),
    val fileSet: BulletinFileSet? = null,
    /** On a row of files posted together: each file's own post, in order. Empty for every other post. */
    val setFiles: List<NoteRecord> = emptyList()
)

/** The posts a row stands for: the files of a set, or the post itself. */
val NoteRecord.files: List<NoteRecord> get() = setFiles.ifEmpty { listOf(this) }

@Serializable
data class NoteChecklistItem(val id: String, val text: String, val done: Boolean)
