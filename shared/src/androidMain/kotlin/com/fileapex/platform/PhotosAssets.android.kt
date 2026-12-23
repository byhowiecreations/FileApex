package com.fileapex.platform

/** Only the iPhone has a Photos library; here no path is a Photos item. */
actual object PhotosAssets {
    actual fun at(path: String): PhotosAssetInfo? = null

    actual fun exists(id: String): Boolean = false

    actual suspend fun read(id: String, onChunk: suspend (ByteArray) -> Unit): Unit =
        throw PhotosAssetUnavailableException("This device has no Photos library")

    actual fun previewJpeg(id: String, edge: Int, quality: Int): ByteArray? = null

    actual suspend fun exportForViewing(id: String): String? = null
}
