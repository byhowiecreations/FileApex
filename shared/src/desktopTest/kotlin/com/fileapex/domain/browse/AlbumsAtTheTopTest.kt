package com.fileapex.domain.browse

import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.network.FileApexClient
import com.fileapex.platform.ExternalFolderAccess
import com.fileapex.platform.ExternalFolders
import com.fileapex.platform.StorageVolume
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import com.fileapex.presentation.explorer.ExplorerMutationActions
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The iPhone's albums sit beside its own folders, so a picture is one tap away and never at risk there. */
class AlbumsAtTheTopTest {
    private lateinit var base: File
    private lateinit var home: File
    private lateinit var library: File
    private lateinit var browser: BrowserCoordinator
    private var allowed = true
    private val trashed = java.util.concurrent.CopyOnWriteArrayList<List<String>>()

    @Before
    fun setUp() {
        base = Files.createTempDirectory("fileapex-albums").toFile().canonicalFile
        home = File(base, "home").also { File(it, "Work").mkdirs(); File(it, "a.txt").writeText("a") }
        library = File(base, "PhotosLibrary").also { File(it, "All Photos").mkdirs(); File(it, "Videos").mkdirs() }
        ExternalFolders.access = object : ExternalFolderAccess {
            override val photosRoot = library.path
            override fun pickFolder() = Unit
            override fun openFolders() = drives()
            override fun forget(path: String) = Unit
            override fun cacheBytes() = 0L
            override fun clearCache() = Unit
            override fun openPhotos(onDone: (String?) -> Unit) = Unit
        }
        browser = BrowserCoordinator(
            BrowseTarget.Local("local", "This device", home.path),
            FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })),
            localDrives = ::drives
        )
    }

    @After
    fun tearDown() {
        ExternalFolders.access = null
        browser.close()
        base.deleteRecursively()
    }

    private fun drives() = if (allowed) listOf(StorageVolume(library.path, "Media", isHome = false, totalBytes = -1, freeBytes = -1)) else emptyList()

    private fun top(force: Boolean = false) = runBlocking { browser.listAt(home.path, force) }

    @Test
    fun theTopListsTheAlbumsBesideItsOwnFolders() {
        assertEquals(listOf("All Photos", "Videos", "Work"), top().directories.map { it.name })
        assertEquals(listOf("a.txt"), top().files.map { it.name })
    }

    @Test
    fun withoutAccessToPhotosOnlyItsOwnFoldersShow() {
        allowed = false
        assertEquals(listOf("Work"), top().directories.map { it.name })
        allowed = true
        assertEquals(listOf("All Photos", "Videos", "Work"), top(force = true).directories.map { it.name })
    }

    @Test
    fun leavingAnAlbumGoesBackToTheTop() {
        top()
        val album = File(library, "Videos").path
        assertEquals(browser.normalizePath(album), browser.resolveWithinRoot(album))
        assertEquals(browser.browseRoot, browser.parentWithinRoot(album))
        assertEquals(browser.normalizePath(album), browser.parentWithinRoot("$album/clip.mov"))
    }

    @Test
    fun anAlbumAddedToTheLibraryShowsAtTheTop() {
        top()
        File(library, "Holiday").mkdirs()
        ExternalFolders.changed()
        assertEquals(listOf("All Photos", "Holiday", "Videos", "Work"), top().directories.map { it.name })
        assertTrue(browser.showsPhotos(home.path))
        assertTrue(!browser.showsPhotos(File(home, "Work").path))
    }

    @Test
    fun selectingEverythingAndDeletingLeavesTheAlbumsAlone() {
        val items = top().let { it.directories + it.files }
        val state = MutableStateFlow(ExplorerUiState())
        val actions = ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), BrowseTarget.Local("local", "This device", home.path), browser, home.path, null, {}, { items },
            trashLocal = { paths -> trashed += paths; true }
        )
        actions.deleteSelected()
        runBlocking { withTimeout(5_000) { while (trashed.isEmpty()) yield() } }
        assertEquals(listOf(listOf("Work", "a.txt")), trashed.map { paths -> paths.map { File(it).name } })
        val album = items.first { it.name == "Videos" }
        actions.renameItem(album, "Renamed")
        actions.moveItem(album, File(home, "Work").path)
        assertTrue(File(library, "Videos").isDirectory)
    }

    @Test
    fun deletingAPictureInTheLibrarySaysWhereToDoItInsteadOfClaimingItWent() {
        top()
        val picture = File(library, "Videos/clip.mov").also { it.writeText("x") }
        val item = RemoteFileItem("clip.mov", picture.path, 1, 0, false, "video/quicktime")
        val state = MutableStateFlow(ExplorerUiState())
        ExplorerMutationActions(
            state, CoroutineScope(Job() + Dispatchers.Unconfined), BrowseTarget.Local("local", "This device", home.path), browser, home.path, null, {}, { listOf(item) },
            trashLocal = { paths -> trashed += paths; true }
        ).deleteItem(item)
        assertTrue(trashed.isEmpty())
        assertNotNull(state.value.statusMessage)
    }
}
