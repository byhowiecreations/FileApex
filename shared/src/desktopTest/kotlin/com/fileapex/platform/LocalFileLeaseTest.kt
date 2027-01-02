package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Two sends of one exported original: the end of the first must never remove the file the second is about to read. */
class LocalFileLeaseTest {
    private val steps = ArrayList<String>()

    private suspend fun lease(prepare: suspend (String) -> Unit = { steps += "prepare" }, block: suspend () -> Unit = { steps += "send" }) =
        withLocalFile("/c/a.jpg", prepare, hold = { steps += "hold" }, release = { steps += "release" }, block = block)

    @Test fun theFileIsHeldBeforeItIsMadeReady() = runBlocking {
        lease()
        assertEquals(listOf("hold", "prepare", "send", "release"), steps)
    }

    @Test fun aFileThatCannotBeMadeReadyIsLetGoAgain() = runBlocking<Unit> {
        assertFailsWith<IllegalStateException> { lease(prepare = { error("gone") }) }
        assertEquals(listOf("hold", "release"), steps)
    }

    @Test fun removalRunsOnlyWhenNobodyHoldsTheFile() {
        val leases = PhotosCacheLeases()
        var removed = 0
        leases.hold("/c/a.jpg")
        leases.hold("/c/a.jpg")
        assertFalse(leases.release("/c/a.jpg") { removed++ })
        leases.ifFree("/c/a.jpg") { removed++ }
        assertEquals(0, removed)
        assertTrue(leases.release("/c/a.jpg") { removed++ })
        assertEquals(1, removed)
        leases.ifFree("/c/a.jpg") { removed++ }
        assertEquals(2, removed)
    }

    /** A send of an album holds its folder like a file; the folder must stay, the send looks for it on disk. */
    @Test fun onlyAPictureIsHeldNeverItsAlbum() {
        val picture = PhotosLibraryPath.Asset("Recents", "id/1", "IMG_0001.HEIC").pathIn("/c/Photos")
        assertTrue(PhotosLibraryPath.isItem("/c/Photos", picture))
        for (path in listOf("/c/Photos", "/c/Photos/Recents", "/elsewhere/a.jpg")) assertFalse(PhotosLibraryPath.isItem("/c/Photos", path))
    }

    /** A cancelled export goes on writing for a while; the next try must not share its file. */
    @Test fun everyExportWritesToAFileOfItsOwn() {
        val first = PhotosExportPart.pathFor("/c/IMG.0001.MOV", "a1")
        val second = PhotosExportPart.pathFor("/c/IMG.0001.MOV", "b2")
        assertTrue(first != second)
        for (part in listOf(first, second)) {
            assertTrue(PhotosExportPart.isPart(part))
            assertEquals("/c/IMG.0001.MOV", PhotosExportPart.targetOf(part))
        }
        assertEquals("/c/IMG.0001.MOV", PhotosExportPart.targetOf("/c/IMG.0001.MOV"))
    }
}
