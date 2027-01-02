package com.fileapex.friends

import com.fileapex.friends.transfer.FriendPhotoCopies
import com.fileapex.friends.transfer.deleteOwnedFriendFile
import com.fileapex.platform.LibraryOriginals
import com.fileapex.platform.PhotosAssetInfo
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A library picture is exported and held for a friend send, and let go exactly once when the send is over. */
class FriendLibraryItemsTest {
    private val dir = createTempDirectory("friend-library").toFile()
    private val held = mutableListOf<String>()
    private val released = mutableListOf<String>()
    private val photo = File(dir, "photos/IMG_0001.txt")
    private val gone = File(dir, "photos/IMG_0002.txt")
    private val ordinary = File(dir, "notes.txt").apply { writeText("abc") }
    private val originals = LibraryOriginals(
        isLibraryPath = { it.startsWith(File(dir, "photos").path) },
        prepare = { path ->
            if (path == gone.path) throw IllegalStateException("gone")
            File(path).apply { parentFile.mkdirs() }.writeText("picture")
        },
        hold = { held += it },
        release = { released += it }
    )

    @After fun clean() { dir.deleteRecursively() }

    @Test
    fun theOriginalIsMadeRealAndHeld() = runBlocking {
        assertEquals(setOf(photo), originals.holdAll(listOf(photo, ordinary)))
        assertTrue(photo.exists())
        assertEquals(listOf(photo.path), held)
        assertEquals(emptyList<String>(), released)
    }

    @Test
    fun oneThatCannotBeExportedIsLetGoAndTheOthersStay() = runBlocking {
        assertEquals(setOf(photo), originals.holdAll(listOf(gone, photo)))
        assertEquals(listOf(gone.path), released)
    }

    @Test
    fun endingTheSendLetsGoOfTheOriginalAndDeletesOnlyCopies() {
        photo.apply { parentFile.mkdirs() }.writeText("picture")
        deleteOwnedFriendFile(photo, originals)
        assertEquals(listOf(photo.path), released)
        assertTrue("the cache decides when it goes", photo.exists())
        deleteOwnedFriendFile(ordinary, originals)
        assertFalse(ordinary.exists())
    }

    @Test
    fun aHeldOriginalEndsWithItsTransferOrAtOnceWhenItIsNotSent() = runBlocking {
        val files = listOf(photo, ordinary)
        val copies = FriendPhotoCopies.of(files, owned = false, clean = false, held = originals.holdAll(files), originals = originals)
        assertTrue(copies.isOwned(photo))
        assertFalse(copies.isOwned(ordinary))
        copies.keeping(emptyList())
        assertEquals(listOf(photo.path), released)
        assertTrue(ordinary.exists())
    }

    private fun knowing(vararg items: PhotosAssetInfo) = LibraryOriginals(
        isLibraryPath = { it.startsWith(File(dir, "photos").path) },
        prepare = { File(it).apply { parentFile.mkdirs() }.writeText("picture") }, hold = { held += it }, release = { released += it; File(it).delete() },
        libraryItem = { path -> items.firstOrNull { path.endsWith(it.fileName) } }
    )

    @Test
    fun onlyAnItemOfKnownSizeWaitsForItsTurn() {
        val library = knowing(PhotosAssetInfo("1", photo.name, 7L, isImage = true), PhotosAssetInfo("2", gone.name, 0L, isImage = false))
        assertEquals(mapOf(photo to 7L), library.exportedLater(listOf(photo, gone, ordinary), clean = false))
    }

    /** Its place and camera details are taken out of the exported file, so the picture has to be there before it is queued. */
    @Test
    fun aPictureThatIsToBeCleanedDoesNotWaitButAVideoDoes() {
        val library = knowing(PhotosAssetInfo("1", photo.name, 7L, isImage = true), PhotosAssetInfo("2", gone.name, 9L, isImage = false))
        assertEquals(mapOf(gone to 9L), library.exportedLater(listOf(photo, gone), clean = true))
    }

    @Test
    fun theOriginalIsThereForTheSendAndLetGoAfterwards() = runBlocking {
        val library = knowing()
        assertEquals("picture", library.whileExported(photo) { if (photo.exists()) photo.readText() else "missing" })
        assertEquals(listOf(photo.path) to listOf(photo.path), held to released)
        library.whileExported(ordinary) { }
        assertTrue(ordinary.exists())
        assertEquals(1, held.size)
    }
}
