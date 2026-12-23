package com.fileapex.platform

actual object PhotosAssets {
    actual fun at(path: String): PhotosAssetInfo? = PhotosLibrary.info(path)

    actual fun exists(id: String): Boolean = PhotosLibrary.exists(id)

    actual suspend fun read(id: String, onChunk: suspend (ByteArray) -> Unit) = PhotosLibrary.read(id, onChunk)

    actual fun previewJpeg(id: String, edge: Int, quality: Int): ByteArray? = PhotosLibrary.previewJpeg(id, edge, quality)

    actual suspend fun exportForViewing(id: String): String? = PhotosLibrary.exportForViewing(id)
}
