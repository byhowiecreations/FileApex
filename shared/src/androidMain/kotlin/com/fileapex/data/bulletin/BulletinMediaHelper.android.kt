package com.fileapex.data.bulletin

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.fileapex.platform.decodeLocalImageFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

actual object BulletinMediaHelper {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    private const val SAMPLE_TARGET_EDGE = 320

    actual fun isImageFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in imageExtensions
    }

    actual fun buildImagePreviewBase64(absolutePath: String): String? {
        val file = File(absolutePath)
        if (!file.isFile || !isImageFile(file.name)) return null
        // The app's own reader, which turns a photo upright.
        val decoded = decodeLocalImageFile(absolutePath, SAMPLE_TARGET_EDGE)?.asAndroidBitmap() ?: return null
        try {
            val fitted = BulletinPreviewFit.encode(BulletinBoardPolicy.IMAGE_PREVIEW_MAX_BYTES) { edge, quality ->
                val scale = minOf(edge.toFloat() / decoded.width, edge.toFloat() / decoded.height, 1f)
                val scaled = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        decoded,
                        (decoded.width * scale).toInt().coerceAtLeast(1),
                        (decoded.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else {
                    decoded
                }
                try {
                    ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
                } finally {
                    if (scaled !== decoded) scaled.recycle()
                }
            } ?: return null
            return Base64.getEncoder().encodeToString(fitted.bytes)
        } finally {
            decoded.recycle()
        }
    }
}
