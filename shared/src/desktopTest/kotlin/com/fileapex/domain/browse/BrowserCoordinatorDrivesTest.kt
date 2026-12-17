package com.fileapex.domain.browse

import com.fileapex.data.transfer.FileTransferService
import com.fileapex.network.FileApexClient
import com.fileapex.platform.StorageVolume
import com.fileapex.presentation.BrowseTarget
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** At the top of a device the drives sit beside its folders, each one a place to open, and nowhere else do they show. */
class BrowserCoordinatorDrivesTest {
    private lateinit var base: File
    private lateinit var home: File
    private lateinit var drive: File
    private var drives: List<StorageVolume> = emptyList()

    @Before
    fun setUp() {
        base = Files.createTempDirectory("fileapex-drives").toFile()
        home = File(base, "home").also { File(it, "Docs").mkdirs(); File(it, "Pictures").mkdirs() }
        drive = File(base, "Backup").also { File(it, "2026").mkdirs() }
        drives = listOf(StorageVolume(drive.absolutePath, "Backup", isHome = false, totalBytes = 100, freeBytes = 50))
    }

    @After
    fun tearDown() {
        base.deleteRecursively()
    }

    private fun coordinator(): BrowserCoordinator {
        val target = BrowseTarget.Local("local", "This device", home.absolutePath)
        return BrowserCoordinator(target, FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })), localDrives = { drives })
    }

    @Test
    fun theTopOfTheDeviceListsOnlyItsFoldersAndNeverItsDrives() = runBlocking {
        val coordinator = coordinator()
        assertEquals(listOf("Docs", "Pictures"), coordinator.listAt(home.absolutePath).directories.map { it.name })
    }

    @Test
    fun aDriveCanBeOpenedAndLeftBackToTheTop() = runBlocking {
        val coordinator = coordinator()
        coordinator.listAt(home.absolutePath)
        val inside = File(drive, "2026").absolutePath
        assertEquals(coordinator.normalizePath(inside), coordinator.resolveWithinRoot(inside))
        assertEquals(coordinator.normalizePath(drive.absolutePath), coordinator.parentWithinRoot(inside))
        assertEquals(coordinator.browseRoot, coordinator.parentWithinRoot(drive.absolutePath))
        assertTrue(coordinator.isDriveRoot(drive.absolutePath))
        assertFalse(coordinator.isDriveRoot(inside))
    }

    @Test
    fun withoutDrivesNothingChanges() = runBlocking {
        drives = emptyList()
        val coordinator = coordinator()
        assertEquals(listOf("Docs", "Pictures"), coordinator.listAt(home.absolutePath).directories.map { it.name })
        assertEquals(coordinator.browseRoot, coordinator.resolveWithinRoot(drive.absolutePath))
        assertTrue(coordinator.places().none { it.isDrive })
    }

    @Test
    fun placesListTheDrivesThenTheUsualFoldersOfTheDevice() = runBlocking {
        val coordinator = coordinator()
        val places = coordinator.places()
        assertEquals(listOf("Backup", "Pictures"), places.map { it.label })
        assertEquals(coordinator.normalizePath(drive.absolutePath), places.first().path)
        assertTrue(coordinator.isDriveRoot(drive.absolutePath))
    }

    @Test
    fun placesFollowADriveBeingPluggedInOrRemoved() = runBlocking {
        drives = emptyList()
        val coordinator = coordinator()
        assertTrue(coordinator.places().none { it.isDrive })
        drives = listOf(StorageVolume(drive.absolutePath, "Backup", isHome = false, totalBytes = 100, freeBytes = 50))
        assertEquals(listOf("Backup", "Pictures"), coordinator.places().map { it.label })
        drives = emptyList()
        assertTrue(coordinator.places().none { it.isDrive })
    }
}
