package com.fileapex.platform

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.fileapex.util.cancellableCatching
import java.io.File

actual fun readLocalFileDetails(absolutePath: String): LocalFileDetails? {
    val file = File(absolutePath)
    if (!file.exists()) return null
    if (!file.isFile) return LocalFileDetails(localCreatedEpochMs(file), null, null, null)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(absolutePath, bounds)
    val isImage = bounds.outWidth > 0 && bounds.outHeight > 0
    val media = if (isImage || mediaKindOfName(file.name) == null) null else mediaInfo(absolutePath)
    return LocalFileDetails(
        createdEpochMs = localCreatedEpochMs(file),
        widthPx = if (isImage) bounds.outWidth else media?.first,
        heightPx = if (isImage) bounds.outHeight else media?.second,
        durationMs = media?.third
    )
}

/** Width, height and length of a video or audio file from its container header; null for a damaged or unsupported one. */
private fun mediaInfo(absolutePath: String): Triple<Int?, Int?, Long?>? {
    val retriever = MediaMetadataRetriever()
    try {
        return cancellableCatching("LocalFileDetails mediaInfo") {
            retriever.setDataSource(absolutePath)
            Triple(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull(),
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull(),
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            )
        }.getOrNull()
    } finally {
        retriever.release()
    }
}
