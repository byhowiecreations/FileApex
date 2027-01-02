package com.fileapex.domain.transfer

import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus
import com.fileapex.data.db.QueuedSourceSnapshot
import com.fileapex.data.db.QueuedTransferSourceKind
import com.fileapex.platform.PhotosAssetInfo
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A picture of the iPhone library has a path but no file until something exports it; picking one has to send it all the same. */
class LibraryItemSendTest {
    private val dir = createTempDirectory("library-send").toFile()
    private val ordinary = File(dir, "notes.txt").apply { writeText("abc") }
    private val photo = "/Library/Photos/Recents/id1/IMG_0001.HEIC"
    private val gone = "/Library/Photos/Recents/id2/IMG_0002.MOV"
    private val library: (String) -> PhotosAssetInfo? = { path ->
        if (path == photo) PhotosAssetInfo("id1", "IMG_0001.HEIC", 4_096L, isImage = true) else null
    }

    @After fun clean() { dir.deleteRecursively() }

    @Test
    fun aPictureThatWasNeverExportedIsSentWithItsSize() {
        val sources = LocalTransferTree.expandAbsolutePaths(listOf(photo, ordinary.path), libraryItem = library)
        assertEquals(listOf("IMG_0001.HEIC" to 4_096L, "notes.txt" to 3L), sources.map { it.fileName to it.sizeBytes })
        assertEquals(photo, sources.first().absolutePath)
    }

    @Test
    fun whatCannotBeSentIsToldApart() {
        val (ready, unavailable) = LocalTransferTree.splitAvailable(listOf(photo, gone, ordinary.path), libraryItem = library)
        assertEquals(listOf(photo, ordinary.path), ready)
        assertEquals(listOf(gone), unavailable)
    }

    private fun snapshot(path: String) = QueuedSourceSnapshot(File(path).name, 3L, path, File(path).name, null, null)

    private fun row(vararg paths: String) = PendingTransferEntity(
        id = "t1", createdAtEpochMs = 1L, status = PendingTransferStatus.Queued.name, sourceKind = QueuedTransferSourceKind.Sources.name,
        sourceJson = Json.encodeToString(ListSerializer(QueuedSourceSnapshot.serializer()), paths.map(::snapshot)),
        pendingDeviceIdsJson = "[]", displayLabel = "x"
    )

    private fun names(entity: PendingTransferEntity) =
        Json.decodeFromString(ListSerializer(QueuedSourceSnapshot.serializer()), entity.sourceJson).map { it.fileName }

    @Test
    fun anOriginalThatCannotBeExportedIsReported() = runBlocking {
        val failed = QueuedTransferSources.prepareLocalSources(row(photo, gone, ordinary.path)) { if (it == gone) throw IllegalStateException("gone") }
        assertEquals(listOf(gone), failed)
    }

    @Test
    fun theOthersGoOnWithoutIt() {
        val split = QueuedTransferSources.withoutPaths(row(photo, gone, ordinary.path), setOf(gone), asideId = "t2")!!
        assertEquals(listOf("IMG_0001.HEIC", "notes.txt"), names(split.going))
        assertEquals("t1", split.going.id)
        assertEquals(listOf("IMG_0002.MOV"), names(split.aside))
        assertEquals("t2", split.aside.id)
    }

    @Test
    fun aRowWithNothingElseLeftIsNotSplit() {
        assertNull(QueuedTransferSources.withoutPaths(row(gone), setOf(gone), asideId = "t2"))
    }

    /** Exporting a long list can push the first originals out of the cache again; the send exports them once more. */
    @Test
    fun anExportThatLeftTheCacheIsNotMissing() {
        assertNull(QueuedTransferSources.missingSourceName(row(photo, ordinary.path)) { library(it) != null })
        assertEquals("IMG_0002.MOV", QueuedTransferSources.missingSourceName(row(photo, gone)) { library(it) != null })
    }
}
