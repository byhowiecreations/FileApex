package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Photos.PHAsset
import platform.Photos.PHImageContentModeAspectFill
import platform.Photos.PHImageManager
import platform.Photos.PHImageRequestOptions
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation

@OptIn(ExperimentalForeignApi::class)
internal actual fun photoJpegData(asset: PHAsset, edge: Int, options: PHImageRequestOptions, quality: Double): NSData? {
    var image: UIImage? = null
    PHImageManager.defaultManager().requestImageForAsset(
        asset, CGSizeMake(edge.toDouble(), edge.toDouble()), PHImageContentModeAspectFill, options
    ) { result, _ -> image = result }
    return image?.let { UIImageJPEGRepresentation(it, quality) }
}
