package com.fileapex.domain.browse

import com.fileapex.data.transfer.FileTransferService
import com.fileapex.network.FileApexClient
import com.fileapex.presentation.BrowseTarget
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** A listing of a local folder may only be kept while something watches that folder. */
class UnwatchedListingTest {
    private val home: File = Files.createTempDirectory("fileapex-unwatched").toFile().canonicalFile
    private val other = File(home, "Other").also { it.mkdirs() }
    private val browser = BrowserCoordinator(
        BrowseTarget.Local("local", "This device", home.path),
        FileTransferService(client = FileApexClient(localDeviceId = { "self-test" })),
        localDrives = { emptyList() }
    )

    @After
    fun clean() {
        browser.close()
        home.deleteRecursively()
    }

    private fun names(folder: File) = runBlocking { browser.listAt(folder.path).files.map { it.name } }

    @Test
    fun aFileThatArrivedWhileAnotherFolderWasOpenShowsOnReturn() {
        assertEquals(emptyList<String>(), names(home))
        browser.keepOnlyWatched(home.path)
        names(other)
        browser.keepOnlyWatched(other.path)
        File(home, "arrived.bin").writeText("x")
        assertEquals(listOf("arrived.bin"), names(home))
    }

    @Test
    fun theFolderStillWatchedStaysCached() {
        names(home)
        names(other)
        browser.keepOnlyWatched(home.path, other.path)
        File(home, "a.bin").writeText("x")
        assertEquals("the watch reloads it", emptyList<String>(), names(home))
    }

    @Test
    fun openingThePlacesMenuKeepsNothingOfAFolderNobodyWatches() {
        names(other)
        browser.keepOnlyWatched(other.path)
        runBlocking { browser.places() }
        File(home, "arrived.bin").writeText("x")
        assertEquals(listOf("arrived.bin"), names(home))
    }
}
