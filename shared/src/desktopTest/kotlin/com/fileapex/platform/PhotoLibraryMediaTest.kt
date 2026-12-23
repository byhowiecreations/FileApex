package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoLibraryMediaTest {
    @Test fun picturesAndVideosThePhotosAppAcceptsAreMedia() {
        listOf("a.jpg", "A.JPEG", "shot.PNG", "IMG_1.HEIC", "x.heif", "anim.gif", "scan.tiff", "clip.mov", "clip.MP4", "v.m4v").forEach {
            assertTrue(PhotoLibraryMedia.isMedia(it), it)
        }
    }

    @Test fun everythingElseStaysOutOfThePhotosLibrary() {
        listOf("notes.txt", "app.apk", "archive.zip", "photo", "photo.jpg.part", ".jpg", "doc.pdf").forEach {
            assertFalse(PhotoLibraryMedia.isMedia(it), it)
        }
    }

    @Test fun videosAreToldApartFromPictures() {
        assertEquals(PhotoLibraryMedia.Kind.Video, PhotoLibraryMedia.kindOf("a.MOV"))
        assertEquals(PhotoLibraryMedia.Kind.Video, PhotoLibraryMedia.kindOf("a.mp4"))
        assertEquals(PhotoLibraryMedia.Kind.Picture, PhotoLibraryMedia.kindOf("a.heic"))
        assertEquals(null, PhotoLibraryMedia.kindOf("a.txt"))
    }
}
