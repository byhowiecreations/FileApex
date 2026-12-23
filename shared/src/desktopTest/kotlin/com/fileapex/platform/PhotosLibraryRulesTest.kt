package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotosLibraryRulesTest {
    private val root = "/var/app/Library/Caches/PhotosLibrary"
    private val id = "106E99A1-4F6A/L0/001"

    @Test fun theRootAnAlbumAndAnAssetAreToldApart() {
        assertEquals(PhotosLibraryPath.Root, PhotosLibraryPath.parse(root, root))
        assertEquals(PhotosLibraryPath.Album("Recents"), PhotosLibraryPath.parse(root, "$root/Recents"))
        assertEquals(PhotosLibraryPath.Asset("Recents", id, "IMG_1.HEIC"), PhotosLibraryPath.parse(root, "$root/Recents/106E99A1-4F6A_L0_001/IMG_1.HEIC"))
    }

    @Test fun aPathBuiltForAnItemLeadsBackToTheSameItem() {
        val asset = PhotosLibraryPath.Asset("Trip", id, "IMG_1 (1).HEIC")
        assertEquals(asset, PhotosLibraryPath.parse(root, asset.pathIn(root)))
    }

    @Test fun twoPhotosWithTheSameCameraNameNeverShareAPath() {
        val older = PhotosLibraryPath.Asset("Recents", "AAAA/L0/001", "IMG_1.HEIC").pathIn(root)
        val newer = PhotosLibraryPath.Asset("Recents", "BBBB/L0/001", "IMG_1.HEIC").pathIn(root)
        assertNotEquals(older, newer)
    }

    @Test fun aPathWithoutALibraryIdNamesNoPhoto() {
        assertNull(PhotosLibraryPath.parse(root, "$root/Recents/IMG_1.HEIC"))
        assertNull(PhotosLibraryPath.parse(root, "$root/Recents/106E_L0_001"))
        assertNull(PhotosLibraryPath.parse(root, "$root/Recents/106E L0_001/IMG_1.HEIC"))
    }

    @Test fun onlyTheItemsOwnNameOrItsNumberedFormIsAccepted() {
        assertTrue(PhotoAssetNames.belongsTo("IMG_1.HEIC", "IMG_1.HEIC"))
        assertTrue(PhotoAssetNames.belongsTo("IMG_1 (2).HEIC", "IMG_1.HEIC"))
        assertFalse(PhotoAssetNames.belongsTo("IMG_2.HEIC", "IMG_1.HEIC"))
        assertFalse(PhotoAssetNames.belongsTo("IMG_1 (x).HEIC", "IMG_1.HEIC"))
        assertFalse(PhotoAssetNames.belongsTo("IMG_1 ().HEIC", "IMG_1.HEIC"))
        assertFalse(PhotoAssetNames.belongsTo("IMG_1 (2).MOV", "IMG_1.HEIC"))
    }

    @Test fun aCameraNameIsOnePathSegment() {
        assertEquals("ab.HEIC", PhotoAssetNames.clean("a/b.HEIC"))
        assertEquals("Photo", PhotoAssetNames.clean("/"))
        assertEquals("Photo", PhotoAssetNames.clean(".."))
    }

    @Test fun pathsOutsideTheRootAreNotPhotos() {
        assertNull(PhotosLibraryPath.parse(root, "/var/app/Documents/a.jpg"))
        assertNull(PhotosLibraryPath.parse(root, "$root-evil/Recents"))
    }

    @Test fun dotDotCannotClimbOutOrAcrossAlbums() {
        assertNull(PhotosLibraryPath.parse(root, "$root/../Documents/a.jpg"))
        assertNull(PhotosLibraryPath.parse(root, "$root/Recents/../../x"))
        assertNull(PhotosLibraryPath.parse(root, "$root/Recents/a/b"))
        assertNull(PhotosLibraryPath.parse(root, "$root/../x"))
        assertNull(PhotosLibraryPath.parse(root, "$root/Recents/.."))
    }

    @Test fun repeatedAssetNamesInOneAlbumGetNumbers() {
        assertEquals(
            listOf("IMG_1.HEIC", "IMG_2.HEIC", "IMG_1 (1).HEIC", "IMG_1 (2).HEIC", "clip", "clip (1)"),
            PhotoAssetNames.unique(listOf("IMG_1.HEIC", "IMG_2.HEIC", "IMG_1.HEIC", "IMG_1.HEIC", "clip", "clip"))
        )
    }

    @Test fun anAlbumTitleBecomesASingleSafeFolderName() {
        assertEquals("Trip  Spain", PhotosLibraryPath.albumFolderName("Trip / Spain"))
        assertEquals("Album", PhotosLibraryPath.albumFolderName(" . "))
    }

    @Test fun theOldestCachedFilesGoFirstUntilTheBoundHolds() {
        val files = listOf(
            CachedPhoto("/c/a", size = 400, usedAt = 3),
            CachedPhoto("/c/b", size = 400, usedAt = 1),
            CachedPhoto("/c/c", size = 400, usedAt = 2)
        )
        assertEquals(listOf("/c/b", "/c/c"), PhotosCachePolicy.evictions(files, maxBytes = 500))
        assertEquals(emptyList(), PhotosCachePolicy.evictions(files, maxBytes = 1200))
    }

    @Test fun allPhotosLeavesVideosToTheirOwnAlbum() {
        assertEquals("mediaType == 1", PhotosAlbumRules.filter(wholeLibrary = true))
        assertNull(PhotosAlbumRules.filter(wholeLibrary = false), "the owner's own album shows everything in it")
    }
}
