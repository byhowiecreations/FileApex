package com.fileapex.data.bulletin

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.settings.BulletinSettings
import com.fileapex.notice.MapKvStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A device that could not open its own rows read them as empty text and passed them on, and other devices replaced good
 * posts with the empty ones. A post with neither sender nor text is never sent, never taken in, and is fetched again.
 */
class BulletinBlankPostTest {
    private val dir = Files.createTempDirectory("fileapex-blank").toFile().also { it.deleteOnExit() }
    private val db = Room.databaseBuilder<FileApexDatabase>(File(dir, "board.db").absolutePath).setDriver(BundledSQLiteDriver()).build()

    @After fun close() = db.close()

    private fun post(id: String, text: String = "text $id", sender: String = "Desk", at: Long = 0L) =
        MessageEntity(id, "devA", sender, text, BulletinContentType.TEXT, 1000L, updatedAt = at)

    private fun blank(id: String, at: Long = 0L) = post(id, "", "", at)

    private fun line(id: String, text: String, stamp: Long = 10, deleted: Boolean = false) =
        ChecklistItemEntity(id, "list", text, false, deleted, 1, stamp, "devA")

    private suspend fun arrive(vararg posts: MessageEntity) =
        db.transactionDao().ingestSyncBatch(posts.toList(), emptyList(), ProcessedPacketEntity("p" + System.nanoTime(), 1L))

    @Test
    fun aBlankPostNeverReplacesAGoodOne() = runBlocking {
        db.messageDao().upsert(post("a", at = 5L))
        arrive(blank("a"))
        assertEquals(post("a", at = 5L), db.messageDao().getById("a"))
    }

    @Test
    fun aBlankPostIsNotTakenInAsNew() = runBlocking {
        arrive(blank("a"))
        assertNull(db.messageDao().getById("a"))
    }

    @Test
    fun aGoodPostReplacesABlankOne() = runBlocking {
        db.messageDao().upsert(blank("a", at = 5L))
        arrive(post("a"))
        assertEquals("text a", db.messageDao().getById("a")!!.content)
        assertEquals("Desk", db.messageDao().getById("a")!!.senderName)
    }

    @Test
    fun aPostThatOnlyLacksASenderNameIsStillAPost() = runBlocking {
        arrive(post("a", sender = ""))
        assertEquals("text a", db.messageDao().getById("a")!!.content)
    }

    @Test
    fun aBlankLineNeverReplacesAGoodOneAndAGoodLineRepairsABlankOne() {
        val good = line("l", "milk")
        assertFalse(BulletinChecklist.replaces(good, line("l", "", stamp = 99)))
        assertFalse(BulletinChecklist.replaces(null, line("l", "")))
        assertTrue(BulletinChecklist.replaces(line("l", ""), good))
        assertTrue(BulletinChecklist.replaces(good, line("l", "", stamp = 99, deleted = true)))
    }

    @Test
    fun aRemovedLineStaysRemovedWhenItsOldTextArrivesAgain() {
        assertFalse(BulletinChecklist.replaces(line("l", "", stamp = 20, deleted = true), line("l", "milk")))
    }

    @Test
    fun blankRowsAreNotSentToAnotherDevice() = runBlocking {
        db.messageDao().upsert(blank("a", at = 5L))
        db.messageDao().upsert(post("b", at = 6L))
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val signing = BulletinItemSigning({ null }, db.bulletinSignatureDao(), { emptySet() }, { null }, json)
        val rows = BulletinChangeRows(db, BulletinSyncItems(BulletinBoardRepository(db)), signing).since(0L, firstPull = true)
        assertEquals(listOf("b"), rows.map { it.item.payloadId })
        assertNull(BulletinSyncItems(BulletinBoardRepository(db)).checklistItem(line("l", "")))
    }

    @Test
    fun aBoardWithABlankPostIsPulledInFullFromEveryKnownDevice() = runBlocking {
        val settings = BulletinSettings(MapKvStore())
        settings.setDeltaCursor("devA", 500L)
        settings.setDeltaCursor("devB", 600L)
        db.messageDao().upsert(post("b", at = 6L))
        assertFalse(BulletinRefetch.whenPostsAreBlank(db.messageDao(), settings))
        assertEquals(500L, settings.deltaCursor("devA"))

        db.messageDao().upsert(blank("a", at = 5L))
        assertTrue(BulletinRefetch.whenPostsAreBlank(db.messageDao(), settings))
        for (id in listOf("devA", "devB")) {
            val cursor = settings.deltaCursor(id)
            assertEquals(BulletinDelta.PullAction.Pull, BulletinDelta.pullAction(700L, cursor, settings.hasBackfilled()))
            assertTrue(BulletinDelta.isSnapshot(cursor, latestChange = 700L, nowMs = 1_800_000_000_000L))
            assertFalse("deletes must come along", BulletinDelta.isFirstPull(cursor))
        }
    }
}
