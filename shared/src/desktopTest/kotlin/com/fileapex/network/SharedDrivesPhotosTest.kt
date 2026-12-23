package com.fileapex.network

import com.fileapex.platform.StorageVolume
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedDrivesPhotosTest {
    private fun volume(path: String) = StorageVolume(path, path, isHome = false, totalBytes = 0, freeBytes = 0)
    private val usb = volume("/Volumes/USB")
    private val photos = volume("/caches/PhotosLibrary")

    @Test fun photosStayPrivateUntilTheirOwnSwitchIsOn() {
        assertEquals(listOf(usb), SharedDrives.offered(listOf(usb, photos), "/caches/PhotosLibrary", shareOtherDrives = true, sharePhotos = false))
        assertEquals(listOf(usb, photos), SharedDrives.offered(listOf(usb, photos), "/caches/PhotosLibrary", shareOtherDrives = true, sharePhotos = true))
    }

    @Test fun theOtherDrivesSwitchDoesNotShareOrHidePhotos() {
        assertEquals(listOf(photos), SharedDrives.offered(listOf(usb, photos), "/caches/PhotosLibrary", shareOtherDrives = false, sharePhotos = true))
        assertEquals(emptyList(), SharedDrives.offered(listOf(usb, photos), "/caches/PhotosLibrary", shareOtherDrives = false, sharePhotos = false))
    }

    @Test fun withoutAPhotosDriveEveryVolumeFollowsTheOtherDrivesSwitch() {
        assertEquals(listOf(usb), SharedDrives.offered(listOf(usb), null, shareOtherDrives = true, sharePhotos = false))
        assertEquals(emptyList(), SharedDrives.offered(listOf(usb), null, shareOtherDrives = false, sharePhotos = true))
    }
}
