package com.fileapex.data.note

import com.fileapex.platform.PhotosAssetUnavailableException
import com.fileapex.platform.PhotosAssets

/** A scratch copy of the Photos item attached to the owner's own note, or null when the library no longer hands it over. */
internal suspend fun exportNotePhotosItem(noteId: String, assetId: String): String? = try {
    PhotosAssets.exportForViewing(assetId)
} catch (e: PhotosAssetUnavailableException) {
    println("NoteRepository: the Photos item of $noteId could not be opened - ${e.message}")
    null
}
