@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.fileapex.util.cancellableCatching
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.UniformTypeIdentifiers.UTTypeJPEG

/** The first frame of the video as a picture no longer than [maxEdge] on its long side; null when the file is not a readable video. */
actual fun decodeVideoPoster(absolutePath: String, maxEdge: Int): ImageBitmap? {
    if (PhotosLibrary.owns(absolutePath)) return PhotosLibrary.thumbnail(absolutePath, maxEdge)
    if (!NSFileManager.defaultManager.fileExistsAtPath(absolutePath)) return null
    return cancellableCatching("VideoPoster decodeVideoPoster") {
        val generator = AVAssetImageGenerator(AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(absolutePath), null))
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSizeMake(maxEdge.toDouble(), maxEdge.toDouble())
        val jpeg = memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            val frame = generator.copyCGImageAtTime(CMTimeMake(0, 600), null, error.ptr) ?: return@memScoped null
            try {
                val data = CFDataCreateMutable(null, 0)
                val type = CFBridgingRetain(UTTypeJPEG.identifier) as CFStringRef?
                val destination = CGImageDestinationCreateWithData(data, type, 1u, null)
                CFBridgingRelease(type)
                if (destination == null) {
                    CFRelease(data)
                    return@memScoped null
                }
                CGImageDestinationAddImage(destination, frame, null)
                val finished = CGImageDestinationFinalize(destination)
                CFRelease(destination)
                val bytes = if (finished) CFDataGetBytePtr(data)?.readBytes(CFDataGetLength(data).toInt()) else null
                CFRelease(data)
                bytes
            } finally {
                CGImageRelease(frame)
            }
        }
        jpeg?.let { decodeImageBytes(it, maxEdge) }
    }.getOrNull()
}
