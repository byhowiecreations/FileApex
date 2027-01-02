package com.fileapex.data.bulletin

import androidx.compose.ui.graphics.asSkiaBitmap
import com.fileapex.platform.decodeLocalImageFile
import java.io.File
import java.util.Base64
import kotlin.math.roundToInt
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect

actual object BulletinMediaHelper {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    actual fun isImageFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in imageExtensions
    }

    actual fun buildImagePreviewBase64(absolutePath: String): String? {
        val file = File(absolutePath)
        if (!file.isFile) return null
        if (!isImageFile(file.name)) return null
        // The app's own reader, which turns a photo upright and keeps its colours.
        val image = decodeLocalImageFile(absolutePath, PREVIEW_SOURCE_EDGE)?.let { Image.makeFromBitmap(it.asSkiaBitmap()) } ?: return null
        val fitted = BulletinPreviewFit.encode(BulletinBoardPolicy.IMAGE_PREVIEW_MAX_BYTES) { edge, quality ->
            val scale = minOf(edge.toFloat() / image.width, edge.toFloat() / image.height, 1f)
            val width = (image.width * scale).roundToInt().coerceAtLeast(1)
            val height = (image.height * scale).roundToInt().coerceAtLeast(1)
            val target = Bitmap().apply { allocPixels(ImageInfo.makeS32(width, height, ColorAlphaType.PREMUL)) }
            Canvas(target).drawImageRect(
                image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(width.toFloat(), height.toFloat()),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true
            )
            checkNotNull(Image.makeFromBitmap(target).encodeToData(EncodedImageFormat.JPEG, quality)).bytes
        } ?: return null
        return Base64.getEncoder().encodeToString(fitted.bytes)
    }

    private const val PREVIEW_SOURCE_EDGE = 1280
}
