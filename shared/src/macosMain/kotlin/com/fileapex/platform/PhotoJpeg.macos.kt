package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AppKit.NSBitmapImageFileType
import platform.AppKit.NSBitmapImageRep
import platform.AppKit.NSImage
import platform.AppKit.NSImageCompressionFactor
import platform.AppKit.representationUsingType
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Photos.PHAsset
import platform.Photos.PHImageContentModeAspectFill
import platform.Photos.PHImageManager
import platform.Photos.PHImageRequestOptions

@OptIn(ExperimentalForeignApi::class)
internal actual fun photoJpegData(asset: PHAsset, edge: Int, options: PHImageRequestOptions, quality: Double): NSData? {
    // PhotoKit names NSImage only as a forward declaration, so it arrives as a plain object.
    var image: Any? = null
    PHImageManager.defaultManager().requestImageForAsset(
        asset, CGSizeMake(edge.toDouble(), edge.toDouble()), PHImageContentModeAspectFill, options
    ) { result, _ -> image = result }
    val pixels = (image as? NSImage)?.TIFFRepresentation?.let { NSBitmapImageRep.imageRepWithData(it) } ?: return null
    return pixels.representationUsingType(NSBitmapImageFileType.NSBitmapImageFileTypeJPEG, mapOf(NSImageCompressionFactor to quality))
}
