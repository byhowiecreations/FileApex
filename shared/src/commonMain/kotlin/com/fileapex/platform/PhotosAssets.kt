package com.fileapex.platform

/** A picture or video in the iPhone Photos library, named by its library id; [sizeBytes] is what the library reports before reading. */
data class PhotosAssetInfo(val id: String, val fileName: String, val sizeBytes: Long, val isImage: Boolean)

/** The item is no longer in the Photos library, or the library refused to hand it over. */
class PhotosAssetUnavailableException(message: String) : IllegalStateException(message)

/**
 * The Photos library read by library id. A Media drive path changes when albums or camera names change; the id does not.
 * Only the iPhone has one: everywhere else no path is a Photos item.
 */
expect object PhotosAssets {
    /** The item behind the Media drive path [path], or null when [path] is not one. */
    fun at(path: String): PhotosAssetInfo?

    fun exists(id: String): Boolean

    /** The original's bytes in order, at the reader's pace. Throws [PhotosAssetUnavailableException] when the item is gone. */
    suspend fun read(id: String, onChunk: suspend (ByteArray) -> Unit)

    /** A JPEG of the item no larger than [edge] pixels at [quality] (1 to 100), or null when the library cannot draw it. */
    fun previewJpeg(id: String, edge: Int, quality: Int): ByteArray?

    /** A scratch copy of the original to open on this device, kept with the other exports; null when the item is gone. */
    suspend fun exportForViewing(id: String): String?
}
