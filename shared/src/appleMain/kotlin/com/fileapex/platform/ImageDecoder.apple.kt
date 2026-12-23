package com.fileapex.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.fileapex.io.File
import com.fileapex.io.isFile
import com.fileapex.io.readBytes
import com.fileapex.util.cancellableCatching
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import kotlin.math.roundToInt

private const val PREVIEW_EDGE_PX = 2560
private const val THUMBNAIL_JPEG_QUALITY = 80

private fun decodeScaled(bytes: ByteArray, maxEdge: Int): Image? {
    if (bytes.isEmpty()) return null
    val edge = maxEdge.coerceAtLeast(16)
    return cancellableCatching("ImageDecoder decodeScaled") {
        val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
        val width = codec.width
        val height = codec.height
        if (width <= 0 || height <= 0) return null
        val decoded = Bitmap()
        decoded.allocPixels(ImageInfo.makeS32(width, height, ColorAlphaType.PREMUL))
        codec.readPixels(decoded)
        val full = Image.makeFromBitmap(decoded)
        val longest = maxOf(width, height)
        if (longest <= edge) return full
        val scale = edge.toFloat() / longest.toFloat()
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap()
        scaled.allocPixels(ImageInfo.makeS32(targetWidth, targetHeight, ColorAlphaType.PREMUL))
        Canvas(scaled).drawImageRect(
            image = full,
            src = Rect.makeXYWH(0f, 0f, width.toFloat(), height.toFloat()),
            dst = Rect.makeXYWH(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat()),
            samplingMode = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE),
            paint = null,
            strict = true
        )
        Image.makeFromBitmap(scaled)
    }.getOrNull()
}

actual fun decodeImageBytes(bytes: ByteArray, maxEdge: Int): ImageBitmap? = decodeScaled(bytes, maxEdge)?.toComposeImageBitmap()

actual fun decodeLocalImageFile(absolutePath: String, maxEdge: Int): ImageBitmap? {
    if (PhotosLibrary.owns(absolutePath)) return PhotosLibrary.thumbnail(absolutePath, maxEdge)
    val file = File(absolutePath)
    if (!file.isFile) return null
    return decodeImageBytes(file.readBytes(), maxEdge)
}

actual fun encodeLocalMediaThumbnailJpeg(absolutePath: String, mimeType: String, maxEdge: Int): ByteArray? {
    if (!mimeType.startsWith("image/")) return null
    if (PhotosLibrary.owns(absolutePath)) return PhotosLibrary.thumbnailJpegBytes(absolutePath, maxEdge)
    val file = File(absolutePath)
    if (!file.isFile) return null
    return decodeScaled(file.readBytes(), maxEdge)?.encodeToData(EncodedImageFormat.JPEG, THUMBNAIL_JPEG_QUALITY)?.bytes
}

actual fun decodeDocumentThumbnail(absolutePath: String, kind: com.fileapex.domain.preview.ThumbnailKind, maxEdge: Int): ImageBitmap? = when (kind) {
    com.fileapex.domain.preview.ThumbnailKind.Pdf -> renderPdfFileFirstPage(absolutePath, maxEdge)
    com.fileapex.domain.preview.ThumbnailKind.Video -> decodeVideoPoster(absolutePath, maxEdge)
    else -> null
}

// One size for every iPhone and iPad: the macOS test target has no UIScreen, and 2560 px covers a full-screen preview on both.
actual fun previewMaxEdgePx(): Int = PREVIEW_EDGE_PX
