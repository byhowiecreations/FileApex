package com.fileapex.domain.share

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.bulletin.BulletinBoardRepository
import com.fileapex.data.bulletin.BulletinContentType
import com.fileapex.data.bulletin.BulletinFileContent
import com.fileapex.data.bulletin.BulletinFileMetadata
import com.fileapex.data.bulletin.BulletinTombstonePayload
import com.fileapex.data.bulletin.MessageEntity
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus
import com.fileapex.data.db.QueuedSourceSnapshot
import com.fileapex.data.db.QueuedTransferSourceKind
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A copy made for a share stays while a post or a queued send needs it, and no longer. */
class StagedShareFilesTest {
    private val dir = Files.createTempDirectory("fileapex-staged").toFile()
    private val root = File(dir, "share-staging")
    private val db = Room.databaseBuilder<FileApexDatabase>(File(dir, "board.db").absolutePath).setDriver(BundledSQLiteDriver()).build()
    private val staged = StagedShareFiles(db, arrivedAt = { it.lastModified() })
    private val now = 1_800_000_000_000L

    @After
    fun close() {
        db.close()
        dir.deleteRecursively()
    }

    private fun file(session: String, name: String, ageHours: Long = 48) = File(root, "$session/$name").apply {
        parentFile.mkdirs()
        writeText("x")
        setLastModified(now - ageHours * 3_600_000L)
    }

    private suspend fun post(id: String, file: File, locked: Boolean = false) = db.messageDao().upsert(
        MessageEntity(
            id, "devA", "Phone",
            "Trip\n" + BulletinFileContent.json.encodeToString(BulletinFileMetadata(fileName = file.name, sizeBytes = 1, sha256 = "s", originNode = "devA", localPath = file.path)),
            BulletinContentType.FILE_METADATA, now, isPinned = locked
        )
    )

    private suspend fun queue(id: String, file: File) = db.pendingTransferDao().upsert(
        PendingTransferEntity(
            id = id, createdAtEpochMs = now, status = PendingTransferStatus.Queued.name, sourceKind = QueuedTransferSourceKind.Sources.name,
            sourceJson = Json.encodeToString(ListSerializer(QueuedSourceSnapshot.serializer()), listOf(QueuedSourceSnapshot(file.name, 1, file.path, file.name))),
            pendingDeviceIdsJson = "[]", displayLabel = "x"
        )
    )

    private suspend fun deletePost(id: String) =
        BulletinBoardRepository(db).applyTombstone(BulletinTombstonePayload(id = id, deletedAt = now, originDeviceId = "devA", remotePurge = false))

    @Test
    fun aFinishedSendKeepsWhatThePostStillServesAndRemovesTheRest() = runBlocking {
        val posted = file("s1", "a.jpg")
        val other = file("s1", "b.jpg")
        post("m", posted)
        staged.release(listOf(posted.path, other.path))
        assertTrue(posted.exists())
        assertFalse(other.exists())
    }

    @Test
    fun deletingThePostRemovesItsCopyAndTheEmptyFolder() = runBlocking {
        val posted = file("s1", "a.jpg")
        post("m", posted)
        deletePost("m")
        assertFalse(posted.exists())
        assertFalse(File(root, "s1").exists())
    }

    @Test
    fun aLockedPostOrAWaitingSendKeepsTheCopy() = runBlocking {
        val locked = file("s1", "a.jpg")
        val waiting = file("s2", "b.jpg")
        post("m1", locked, locked = true)
        post("m2", waiting)
        queue("t", waiting)
        deletePost("m1")
        deletePost("m2")
        assertTrue(locked.exists())
        assertTrue(waiting.exists())
    }

    @Test
    fun deletingAPostNeverTouchesTheOriginalFile() = runBlocking {
        val original = File(dir, "DCIM/a.jpg").apply { parentFile.mkdirs(); writeText("x") }
        post("m", original)
        deletePost("m")
        assertTrue(original.exists())
    }

    @Test
    fun theSweepRemovesOnlyOldCopiesNothingNeeds() = runBlocking {
        val leftover = file("s1", "a.jpg")
        val fresh = file("s2", "b.jpg", ageHours = 1)
        val posted = file("s3", "c.jpg")
        val waiting = file("s4", "d.jpg")
        post("m", posted)
        queue("t", waiting)
        staged.sweep(root.path, now)
        assertFalse(leftover.exists())
        assertFalse(File(root, "s1").exists())
        assertTrue(fresh.exists() && posted.exists() && waiting.exists())
    }

    @Test
    fun nothingIsRemovedWhileAPostOrAQueuedSendCannotBeRead() = runBlocking {
        val leftover = file("s1", "a.jpg")
        db.messageDao().upsert(MessageEntity("m", "devA", "", "", BulletinContentType.FILE_METADATA, now))
        staged.sweep(root.path, now)
        staged.release(listOf(leftover.path))
        assertTrue(leftover.exists())
        db.messageDao().deleteAllMessages()
        queue("t", leftover)
        db.pendingTransferDao().upsert(db.pendingTransferDao().getById("t")!!.copy(sourceJson = ""))
        staged.sweep(root.path, now)
        assertTrue(leftover.exists())
    }
}
