package com.fileapex.platform

import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.browse.BrowserCoordinator
import com.fileapex.network.FileApexClient
import com.fileapex.presentation.BrowseTarget
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Nothing on disk changes when the Photos library does, so a listing of it is renewed by the library's own signal. */
class ExternalFolderChangesTest {
    private lateinit var base: File
    private lateinit var album: File
    private lateinit var docs: File
    private lateinit var browser: BrowserCoordinator

    @Before
    fun setUp() {
        base = Files.createTempDirectory("fileapex-photos-changes").toFile().canonicalFile
        docs = File(base, "home/Docs").also { it.mkdirs() }
        album = File(base, "PhotosLibrary/All Photos").also { it.mkdirs() }
        ExternalFolders.access = object : ExternalFolderAccess {
            override val photosRoot = album.parent
            override fun pickFolder() = Unit
            override fun openFolders() = emptyList<StorageVolume>()
            override fun forget(path: String) = Unit
            override fun cacheBytes() = 0L
            override fun clearCache() = Unit
            override fun openPhotos(onDone: (String?) -> Unit) = Unit
        }
        browser = BrowserCoordinator(
            BrowseTarget.Local("local", "This device", File(base, "home").path),
            FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })),
            localDrives = { emptyList() }
        )
    }

    @After
    fun tearDown() {
        ExternalFolders.access = null
        browser.close()
        base.deleteRecursively()
    }

    private fun namesIn(folder: File) = runBlocking { browser.listAt(folder.path).files.map { it.name } }

    @Test
    fun anAlbumOpenedAgainAfterTheLibraryChangedIsReadAgain() {
        File(album, "a.jpg").writeText("a")
        assertEquals(listOf("a.jpg"), namesIn(album))
        File(album, "b.jpg").writeText("b")
        assertEquals("the listing comes from the cache until something says it changed", listOf("a.jpg"), namesIn(album))
        ExternalFolders.changed()
        assertEquals(listOf("a.jpg", "b.jpg"), namesIn(album))
    }

    @Test
    fun aLibraryChangeLeavesTheOtherFoldersCached() {
        File(docs, "a.txt").writeText("a")
        assertEquals(listOf("a.txt"), namesIn(docs))
        File(docs, "b.txt").writeText("b")
        ExternalFolders.changed()
        assertEquals(listOf("a.txt"), namesIn(docs))
    }

    @Test
    fun aListingServedToAPeerIsReadAgainAfterTheLibraryChanged() {
        val served = com.fileapex.data.files.LocalFileRepository()
        fun names() = served.listDirectory(album.path).getOrThrow().files.map { it.name }
        File(album, "a.jpg").writeText("a")
        assertEquals(listOf("a.jpg"), names())
        File(album, "b.jpg").writeText("b")
        ExternalFolders.changed()
        assertEquals(listOf("a.jpg", "b.jpg"), names())
    }

    @Test
    fun anOpenAlbumIsToldAboutAChangeAndAnotherFolderIsNot() {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var open = album.path
        var told = 0
        scope.launch { ExternalFolders.photosChanges { open }.collect { told++ } }
        assertEquals("nothing has changed yet", 0, told)
        ExternalFolders.changed()
        assertEquals(1, told)
        open = docs.path
        ExternalFolders.changed()
        assertEquals(1, told)
        scope.cancel()
    }
}
