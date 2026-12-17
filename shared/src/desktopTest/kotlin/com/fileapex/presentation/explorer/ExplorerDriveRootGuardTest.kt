package com.fileapex.presentation.explorer

import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.browse.BrowserCoordinator
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.network.FileApexClient
import com.fileapex.platform.StorageVolume
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A drive shown at the top of a device is a place to open: it is never deleted, renamed or moved from the explorer. */
class ExplorerDriveRootGuardTest {
    private lateinit var base: File
    private lateinit var home: File
    private lateinit var drive: File
    private lateinit var mutations: ExplorerMutationActions
    private val trashed = mutableListOf<List<String>>()

    @Before
    fun setUp() {
        base = Files.createTempDirectory("fileapex-driveguard").toFile()
        home = File(base, "home").also { File(it, "Docs").mkdirs() }
        drive = File(base, "Backup").also { it.mkdirs() }
        val target = BrowseTarget.Local("local", "This device", home.absolutePath)
        val browser = BrowserCoordinator(
            target,
            FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })),
            localDrives = { listOf(StorageVolume(drive.absolutePath, "Backup", isHome = false, totalBytes = 1, freeBytes = 1)) }
        )
        runBlocking { browser.listAt(home.absolutePath) }
        val driveItem = RemoteFileItem("Backup", drive.absolutePath, 0, 0, true, "")
        val state = MutableStateFlow(ExplorerUiState(contentDirectories = listOf(driveItem)))
        mutations = ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), target, browser, home.absolutePath, null, {}, { listOf(driveItem) },
            trashLocal = { paths -> trashed += paths; true }
        )
    }

    @After
    fun tearDown() {
        base.deleteRecursively()
    }

    private fun driveItem() = RemoteFileItem("Backup", drive.absolutePath, 0, 0, true, "")

    @Test
    fun aDriveIsNeverSentToTheTrash() {
        mutations.deleteItem(driveItem())
        mutations.deleteSelected()
        assertTrue(trashed.isEmpty())
    }

    @Test
    fun aDriveIsNeverRenamedOrMoved() {
        mutations.renameItem(driveItem(), "Renamed")
        mutations.moveItem(driveItem(), File(home, "Docs").absolutePath)
        assertTrue(drive.isDirectory)
        assertEquals(emptyList<String>(), File(home, "Docs").list()!!.toList())
    }
}
