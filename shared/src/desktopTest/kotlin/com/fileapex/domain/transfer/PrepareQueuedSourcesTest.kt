package com.fileapex.domain.transfer

import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus
import com.fileapex.data.db.QueuedSourceSnapshot
import com.fileapex.data.db.QueuedTransferSourceKind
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
}
