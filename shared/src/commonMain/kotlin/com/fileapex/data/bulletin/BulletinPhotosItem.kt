package com.fileapex.data.bulletin

import com.fileapex.platform.PhotosAssetInfo
import com.fileapex.platform.PhotosAssets
import com.fileapex.security.crypto.Sha256Digest
import com.fileapex.util.Base64Std

/** An own post whose file is an iPhone Photos item: the original is read once to hash and count it, and nothing is written to disk. */
internal object BulletinPhotosItem {
    suspend fun metadata(
        item: PhotosAssetInfo,
        originNode: String,
        read: suspend (id: String, onChunk: suspend (ByteArray) -> Unit) -> Unit = PhotosAssets::read,
        previewJpeg: (id: String, edge: Int, quality: Int) -> ByteArray? = PhotosAssets::previewJpeg
    ): BulletinFileMetadata {
        val digest = Sha256Digest()
        var size = 0L
        read(item.id) { chunk ->
            digest.update(chunk)
            size += chunk.size
        }
        return BulletinFileMetadata(
            fileName = item.fileName,
            sizeBytes = size,
            sha256 = digest.digest().toHexString(),
            originNode = originNode,
            previewBase64 = if (item.isImage) preview(item.id, previewJpeg) else null,
            photosAssetId = item.id
        )
    }

    /** The same size budget as a preview built from a file; a picture the library cannot draw posts without one. */
    private fun preview(id: String, previewJpeg: (id: String, edge: Int, quality: Int) -> ByteArray?): String? {
        var unavailable = false
        val fitted = BulletinPreviewFit.encode(BulletinBoardPolicy.IMAGE_PREVIEW_MAX_BYTES) { edge, quality ->
            previewJpeg(id, edge, quality) ?: ByteArray(0).also { unavailable = true }
        } ?: return null
        return if (unavailable) null else Base64Std.encode(fitted.bytes)
    }
}
