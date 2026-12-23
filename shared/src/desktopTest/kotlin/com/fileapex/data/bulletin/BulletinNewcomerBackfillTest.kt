package com.fileapex.data.bulletin

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.PairedDeviceEntity
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A device that just joined holds no board, so it is sent the live posts and nothing about deleted ones. */
class BulletinNewcomerBackfillTest {
    private val dir: File = Files.createTempDirectory("fileapex-newcomer").toFile().also { it.deleteOnExit() }

    private fun open(): FileApexDatabase =
        Room.databaseBuilder<FileApexDatabase>(File(dir, "fileapex-" + System.nanoTime() + ".db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .build()

    private fun message(id: String, deleted: Boolean = false) =
        MessageEntity(id, "devA", "Desk", "text $id", BulletinContentType.CHECKLIST, 1000L, isDeleted = deleted, updatedAt = 5)

    private fun flag(id: String, messageId: String) = MessageFlagEntity(id, messageId, "locked", true, 10, "devA")

    private fun line(id: String, messageId: String) = ChecklistItemEntity(id, messageId, id, false, false, 1, 10, "devA")

    private fun peer(code: Int) = PairedDeviceEntity(
        deviceId = "fx-new", deviceName = "New", lastKnownIp = "192.168.1.9", port = 8080, publicKeyHash = "h",
        publicKey = "k", rootPath = "/", clusterVersion = 1L, clientVersionCode = code
    )

    private suspend fun board(db: FileApexDatabase) {
        db.messageDao().upsert(message("live"))
        db.messageDao().upsert(message("gone", deleted = true))
        db.tombstoneDao().insert(TombstoneEntity("gone", deletedAt = 20, originDeviceId = "devA", updatedAt = 20))
        val tx = db.transactionDao()
        assertTrue(tx.applyFlag(flag("f-live", "live"), 30))
        assertTrue(tx.applyFlag(flag("f-gone", "gone"), 30))
        assertTrue(tx.applyChecklistItem(line("l-live", "live"), 30))
        assertTrue(tx.applyChecklistItem(line("l-gone", "gone"), 30))
    }

    @Test
    fun onlyFlagsAndLinesOfLivePostsAreReadForANewcomer() = runBlocking {
        val db = open()
        board(db)
        assertEquals(listOf("f-live"), db.messageFlagDao().getOnLiveMessages().map { it.flagId })
        assertEquals(listOf("l-live"), db.checklistItemDao().getOnLiveMessages().map { it.itemId })
        db.close()
    }

    @Test
    fun thePairingPushCarriesNoDeletionRecordsAndNothingOfPostsItDoesNotSend() {
        val entries = BulletinPairingResend.entries(
            peer(219),
            messageIds = listOf("live"),
            flags = listOf(flag("f-live", "live"), flag("f-other", "other")),
            lines = listOf(line("l-live", "live"), line("l-other", "other")),
            now = 1
        )
        assertEquals(
            listOf(BulletinPayloadType.MESSAGE to "live", BulletinPayloadType.FLAG to "f-live", BulletinPayloadType.CHECKLIST_ITEM to "l-live"),
            entries.map { it.payloadType to it.payloadId }
        )
        assertFalse(entries.any { it.payloadType == BulletinPayloadType.TOMBSTONE })
    }

    @Test
    fun onlyADeviceThatNeverPulledIsANewcomer() {
        assertTrue(BulletinDelta.isFirstPull(0L))
        assertFalse(BulletinDelta.isFirstPull(1L))
        // A stale or reset cursor still gets the full snapshot with deletion records: that device may hold posts deleted since.
        assertTrue(BulletinDelta.isSnapshot(1L, latestChange = 0L, nowMs = 2L))
        assertFalse(BulletinDelta.isFirstPull(1L))
    }
}
