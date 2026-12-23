@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.di.FileApexServices
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSURL
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetChangeRequest
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary

/** Received pictures and videos also go into the Photos library; the add-only permission is asked the first time. */
internal object PhotosLibrarySaver {
    fun save(paths: List<String>) {
        if (!FileApexServices.settings.sharing.saveMediaToPhotos.value) return
        val media = paths.mapNotNull { path -> PhotoLibraryMedia.kindOf(path.substringAfterLast('/'))?.let { path to it } }
        if (media.isEmpty()) return
        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) { status ->
            if (status != PHAuthorizationStatusAuthorized && status != PHAuthorizationStatusLimited) {
                println("PhotosLibrarySaver: no permission to add to Photos")
                return@requestAuthorizationForAccessLevel
            }
            PHPhotoLibrary.sharedPhotoLibrary().performChanges({
                media.forEach { (path, kind) ->
                    val url = NSURL.fileURLWithPath(path)
                    when (kind) {
                        PhotoLibraryMedia.Kind.Picture -> PHAssetChangeRequest.creationRequestForAssetFromImageAtFileURL(url)
                        PhotoLibraryMedia.Kind.Video -> PHAssetChangeRequest.creationRequestForAssetFromVideoAtFileURL(url)
                    }
                }
            }) { success, error ->
                if (!success) println("PhotosLibrarySaver: saving to Photos failed - ${error?.code}")
            }
        }
    }
}
