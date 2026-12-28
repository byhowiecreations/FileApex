package com.fileapex.platform

import platform.Foundation.NSData
import platform.Photos.PHAsset
import platform.Photos.PHImageRequestOptions

/** A picture of the Photos library as JPEG, filling a square of [edge]. The image type is UIKit's on iOS and AppKit's on the Mac. */
internal expect fun photoJpegData(asset: PHAsset, edge: Int, options: PHImageRequestOptions, quality: Double): NSData?
