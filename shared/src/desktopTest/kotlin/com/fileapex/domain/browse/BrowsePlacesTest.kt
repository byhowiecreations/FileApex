package com.fileapex.domain.browse

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.platform.StorageVolume
import org.junit.Assert.assertEquals
import org.junit.Test

/** The short menu of places on a device: its other drives first, then the usual folders it actually has. */
class BrowsePlacesTest {
    private fun folder(name: String) = RemoteFileItem(name, "/home/$name", 0L, 0L, true, "inode/directory")
    private fun file(name: String) = RemoteFileItem(name, "/home/$name", 1L, 0L, false, "text/plain")
    private fun volume(label: String, path: String) = StorageVolume(path, label, isHome = false, totalBytes = 10, freeBytes = 5)

    private val windowsDrives = listOf(volume("C:", "C:\\"), volume("D:", "D:\\"))

    @Test
    fun withAnotherDriveEveryDriveIsOfferedIncludingTheOneHoldingHome() {
        val places = BrowsePlaces.of(emptyList(), windowsDrives, "C:/Users/cliff")
        assertEquals(listOf("C:", "D:"), places.map { it.label })
        assertEquals(listOf(true, true), places.map { it.isDrive })
        assertEquals(listOf("C:", "D:"), places.map { it.path })
    }

    @Test
    fun aSingleDriveHoldingHomeIsNotWorthAMenuEntry() {
        assertEquals(emptyList<BrowsePlace>(), BrowsePlaces.of(emptyList(), windowsDrives.take(1), "C:/Users/cliff"))
    }

    @Test
    fun anExternalDriveIsOfferedWhenHomeIsOnTheStartupDisk() {
        val places = BrowsePlaces.of(emptyList(), listOf(volume("ADATA", "/Volumes/ADATA")), "/Users/cliff")
        assertEquals(listOf("ADATA"), places.map { it.label })
        assertEquals("/Volumes/ADATA", places.single().path)
    }

    @Test
    fun drivesComeFirstThenTheUsualFoldersInAFixedOrder() {
        val root = listOf(folder("Music"), folder("zzz"), folder("Documents"), folder("Pictures"))
        val places = BrowsePlaces.of(root, listOf(volume("USB", "/Volumes/USB")), "/Users/cliff")
        assertEquals(listOf("USB", "Documents", "Pictures", "Music"), places.map { it.label })
        assertEquals(listOf(true, false, false, false), places.map { it.isDrive })
        assertEquals("/home/Pictures", places.first { it.label == "Pictures" }.path)
    }

    @Test
    fun foldersThatAreNotThereAreNotOfferedAndFilesAreIgnored() {
        val places = BrowsePlaces.of(listOf(folder("Documents"), file("Pictures"), folder("Projects")), emptyList(), "/Users/cliff")
        assertEquals(listOf("Documents"), places.map { it.label })
    }

    @Test
    fun namesMatchWithoutCaseAndEachFolderAppearsOnce() {
        val root = listOf(folder("pictures"), folder("PICTURES"), folder("screenshots"), folder("Videos"), folder("Movies"))
        assertEquals(listOf("pictures", "screenshots", "Movies", "Videos"), BrowsePlaces.of(root, emptyList(), "/x").map { it.label })
    }

    @Test
    fun aDeviceWithNothingToOfferGivesAnEmptyList() {
        assertEquals(emptyList<BrowsePlace>(), BrowsePlaces.of(emptyList(), emptyList(), "/x"))
    }

    private fun inside(parent: String, vararg names: String) = "/home/$parent" to names.map { RemoteFileItem(it, "/home/$parent/$it", 0L, 0L, true, "inode/directory") }

    @Test
    fun theCameraFolderUnderDcimIsOfferedAsCamera() {
        val places = BrowsePlaces.of(listOf(folder("DCIM")), emptyList(), "/x", mapOf(inside("DCIM", "Camera", ".thumbnails")))
        assertEquals(listOf("Camera"), places.map { it.label })
        assertEquals("/home/DCIM/Camera", places.single().path)
    }

    @Test
    fun dcimItselfIsOfferedWhenItHasNoCameraFolder() {
        val places = BrowsePlaces.of(listOf(folder("DCIM")), emptyList(), "/x", mapOf(inside("DCIM", "100ANDRO")))
        assertEquals(listOf("DCIM"), places.map { it.label })
        assertEquals("/home/DCIM", places.single().path)
    }

    @Test
    fun screenshotsAreFoundUnderPicturesOrDcimWhateverTheCase() {
        val inPictures = BrowsePlaces.of(listOf(folder("Pictures")), emptyList(), "/x", mapOf(inside("Pictures", "ScreenShots")))
        assertEquals(listOf("Pictures", "Screenshots"), inPictures.map { it.label })
        assertEquals("/home/Pictures/ScreenShots", inPictures.last().path)
        val inDcim = BrowsePlaces.of(listOf(folder("DCIM")), emptyList(), "/x", mapOf(inside("DCIM", "Camera", "Screenshots")))
        assertEquals(listOf("Camera", "Screenshots"), inDcim.map { it.label })
    }

    @Test
    fun screenRecordingsAreFoundByTheNamesMakersUse() {
        val names = listOf("Screen recordings", "ScreenRecorder", "Screen Recorder", "screenrecords", "ScreenRecordings", "Screenrecord")
        names.forEach { name ->
            val places = BrowsePlaces.of(listOf(folder("Movies")), emptyList(), "/x", mapOf(inside("Movies", name, "Holiday")))
            assertEquals(name, listOf("Movies", "Screen recordings"), places.map { it.label })
            assertEquals(name, "/home/Movies/$name", places.last().path)
        }
        val inDcim = BrowsePlaces.of(listOf(folder("DCIM")), emptyList(), "/x", mapOf(inside("DCIM", "Camera", "Screen recordings")))
        assertEquals(listOf("Camera", "Screen recordings"), inDcim.map { it.label })
    }

    @Test
    fun aFolderThatOnlyLooksSimilarIsNotTakenForRecordings() {
        val places = BrowsePlaces.of(listOf(folder("Movies")), emptyList(), "/x", mapOf(inside("Movies", "Screen savers", "Records")))
        assertEquals(listOf("Movies"), places.map { it.label })
    }

    @Test
    fun theDownloadFolderIsOfferedWhetherNamedDownloadOrDownloads() {
        assertEquals(listOf("Download"), BrowsePlaces.of(listOf(folder("Download")), emptyList(), "/x").map { it.label })
        assertEquals(listOf("Downloads"), BrowsePlaces.of(listOf(folder("Downloads")), emptyList(), "/x").map { it.label })
    }

    @Test
    fun aTopLevelScreenshotsFolderWinsOverANestedOne() {
        val places = BrowsePlaces.of(listOf(folder("Screenshots"), folder("Pictures")), emptyList(), "/x", mapOf(inside("Pictures", "Screenshots")))
        assertEquals(listOf("Pictures", "Screenshots"), places.map { it.label })
        assertEquals("/home/Screenshots", places.last().path)
    }

    @Test
    fun theFoldersToLookInsideAreTheOnesThatHoldMedia() {
        assertEquals(listOf("DCIM", "Pictures", "Movies", "MIUI"), BrowsePlaces.nestedParents)
    }

    @Test
    fun aDriveCarriesItsFreeSpaceAndAFolderHasNone() {
        val places = BrowsePlaces.of(listOf(folder("Desktop")), windowsDrives, "C:/Users/cliff")
        assertEquals(5L, places.first { it.isDrive }.freeBytes)
        assertEquals(-1L, places.first { !it.isDrive }.freeBytes)
    }

    @Test
    fun aRemovableDriveStaysFlaggedSoTheMenuCanSetItApart() {
        val drives = listOf(volume("C:", "C:\\"), volume("F:", "F:\\").copy(isRemovable = true))
        val places = BrowsePlaces.of(emptyList(), drives, "C:/Users/cliff")
        assertEquals(listOf(false, true), places.map { it.isRemovable })
    }

    @Test
    fun aDriveCarriesItsKindToTheMenu() {
        val drives = listOf(volume("C:", "C:\\").copy(kind = com.fileapex.platform.DriveKind.Nvme), volume("D:", "D:\\"))
        val places = BrowsePlaces.of(emptyList(), drives, "C:/Users/cliff")
        assertEquals(listOf(com.fileapex.platform.DriveKind.Nvme, com.fileapex.platform.DriveKind.Unknown), places.map { it.kind })
    }
}
