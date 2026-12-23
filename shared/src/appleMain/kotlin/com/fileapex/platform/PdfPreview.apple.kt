@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextGetData
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawPDFPage
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGDataProviderCreateWithData
import platform.CoreGraphics.CGDataProviderRelease
import platform.CoreGraphics.CGPDFDocumentCreateWithProvider
import platform.CoreGraphics.CGPDFDocumentCreateWithURL
import platform.CoreFoundation.CFURLRef
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.CoreGraphics.CGPDFDocumentGetNumberOfPages
import platform.CoreGraphics.CGPDFDocumentGetPage
import platform.CoreGraphics.CGPDFDocumentRelease
import platform.CoreGraphics.CGPDFPageGetBoxRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.kCGPDFCropBox
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.useContents
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import kotlin.math.roundToInt

actual fun canRenderPdf(): Boolean = true

actual fun renderPdfPages(bytes: ByteArray, widthPx: Int, maxPages: Int): List<ImageBitmap> {
    if (bytes.isEmpty() || widthPx <= 0 || maxPages <= 0) return emptyList()
    return bytes.usePinned { pinned ->
        val provider = CGDataProviderCreateWithData(null, pinned.addressOf(0), bytes.size.toULong(), null) ?: return@usePinned emptyList()
        val document = CGPDFDocumentCreateWithProvider(provider)
        CGDataProviderRelease(provider)
        if (document == null) return@usePinned emptyList()
        try {
            (1..minOf(CGPDFDocumentGetNumberOfPages(document).toInt(), maxPages)).mapNotNull { number ->
                CGPDFDocumentGetPage(document, number.toULong())?.let { renderPage(it, widthPx) }
            }
        } finally {
            CGPDFDocumentRelease(document)
        }
    }
}

/** The first page of a PDF file, read by CoreGraphics from the path so the file is never held in memory whole. */
internal fun renderPdfFileFirstPage(absolutePath: String, widthPx: Int): ImageBitmap? {
    if (widthPx <= 0 || !NSFileManager.defaultManager.fileExistsAtPath(absolutePath)) return null
    val url = CFBridgingRetain(NSURL.fileURLWithPath(absolutePath)) as CFURLRef?
    val document = CGPDFDocumentCreateWithURL(url)
    CFBridgingRelease(url)
    if (document == null) return null
    try {
        return CGPDFDocumentGetPage(document, 1u)?.let { renderPage(it, widthPx) }
    } finally {
        CGPDFDocumentRelease(document)
    }
}

private fun renderPage(page: platform.CoreGraphics.CGPDFPageRef, widthPx: Int): ImageBitmap? {
    val (pageWidth, pageHeight) = CGPDFPageGetBoxRect(page, kCGPDFCropBox).useContents { size.width to size.height }
    if (pageWidth <= 0.0 || pageHeight <= 0.0) return null
    val scale = widthPx / pageWidth
    val heightPx = (pageHeight * scale).roundToInt().coerceAtLeast(1)
    val space = CGColorSpaceCreateDeviceRGB()
    val context = CGBitmapContextCreate(null, widthPx.toULong(), heightPx.toULong(), 8u, (widthPx * 4).toULong(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value or kCGBitmapByteOrder32Big)
    CGColorSpaceRelease(space)
    if (context == null) return null
    try {
        CGContextSetRGBFillColor(context, 1.0, 1.0, 1.0, 1.0)
        CGContextFillRect(context, CGRectMake(0.0, 0.0, widthPx.toDouble(), heightPx.toDouble()))
        CGContextScaleCTM(context, scale, scale)
        CGContextDrawPDFPage(context, page)
        val pixels = CGBitmapContextGetData(context)?.readBytes(widthPx * 4 * heightPx) ?: return null
        val bitmap = Bitmap()
        bitmap.allocPixels(ImageInfo(widthPx, heightPx, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        bitmap.installPixels(pixels)
        return Image.makeFromBitmap(bitmap).toComposeImageBitmap()
    } finally {
        CGContextRelease(context)
    }
}
