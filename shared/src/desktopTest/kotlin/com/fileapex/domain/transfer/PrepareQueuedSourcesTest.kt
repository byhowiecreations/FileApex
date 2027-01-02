package com.fileapex.domain.transfer

import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus
import com.fileapex.data.db.QueuedSourceSnapshot
import com.fileapex.data.db.QueuedTransferSourceKind
import com.fileapex.platform.PhotosAssetInfo
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** A queued file that only exists as a listing (the iPhone's Media drive) is made real before the queue checks that it is there. */
class PrepareQueuedSourcesTest {
    private fun row(kind: QueuedTransferSourceKind, sourceJson: String) = PendingTransferEntity(
        id = "t1", createdAtEpochMs = 1L, status = PendingTransferStatus.Queued.name, sourceKind = kind.name,
        sourceJson = sourceJson, pendingDeviceIdsJson = "[]", displayLabel = "x"
    )

    @Test fun everyLocalPathIsPreparedInOrder() = runBlocking {
        val seen = ArrayList<String>()
        val entity = row(QueuedTransferSourceKind.LocalRoots, Json.encodeToString(ListSerializer(String.serializer()), listOf("/a/1.jpg", "/a/2.mov")))
        QueuedTransferSources.prepareLocalSources(entity) { seen.add(it) }
        assertEquals(listOf("/a/1.jpg", "/a/2.mov"), seen)
    }

    @Test fun remoteSourcesAreNotPrepared() = runBlocking {
        val seen = ArrayList<String>()
        val snapshots = listOf(
            QueuedSourceSnapshot("l.jpg", 1, "/l.jpg", "l.jpg", null, null),
            QueuedSourceSnapshot("r.jpg", 1, "/r.jpg", "r.jpg", "10.0.0.2", 8080)
        )
        val entity = row(QueuedTransferSourceKind.Sources, Json.encodeToString(ListSerializer(QueuedSourceSnapshot.serializer()), snapshots))
        QueuedTransferSources.prepareLocalSources(entity) { seen.add(it) }
        assertEquals(listOf("/l.jpg"), seen)
    }

    @Test fun aPictureThatLeftTheLibraryDoesNotStopTheOthers() = runBlocking {
        val seen = ArrayList<String>()
        val entity = row(QueuedTransferSourceKind.LocalRoots, Json.encodeToString(ListSerializer(String.serializer()), listOf("/gone.jpg", "/b.jpg")))
        QueuedTransferSources.prepareLocalSources(entity) { if (it == "/gone.jpg") throw IllegalStateException("gone") else seen.add(it) }
        assertEquals(listOf("/b.jpg"), seen)
    }

    private fun roots(vararg paths: String) = row(QueuedTransferSourceKind.LocalRoots, Json.encodeToString(ListSerializer(String.serializer()), paths.toList()))
    private fun item(path: String, size: Long) = PhotosAssetInfo(path, path.substringAfterLast('/'), size, isImage = false)

    /** The phone keeps a limited amount of exports: what does not fit would be written, thrown away and written again for its turn. */
    @Test fun onlyWhatFitsInTheCacheIsExportedAhead() = runBlocking {
        val seen = ArrayList<String>()
        val failed = QueuedTransferSources.prepareLocalSources(roots("/p/1", "/p/2", "/p/3", "/notes.txt"), budgetBytes = 100L,
            libraryItem = { if (it.startsWith("/p/")) item(it, 60L) else null }, isLibraryPath = { it.startsWith("/p/") }) { seen.add(it) }
        assertEquals(listOf("/p/1", "/notes.txt"), seen)
        assertEquals(emptyList<String>(), failed)
    }

    @Test fun anItemThatLeftTheLibraryIsFoundWithoutAnExport() = runBlocking {
        val failed = QueuedTransferSources.prepareLocalSources(roots("/p/1", "/p/gone"), budgetBytes = 0L,
            libraryItem = { if (it == "/p/1") item(it, 60L) else null }, isLibraryPath = { it.startsWith("/p/") }) { error("no export") }
        assertEquals(listOf("/p/gone"), failed)
    }
}
