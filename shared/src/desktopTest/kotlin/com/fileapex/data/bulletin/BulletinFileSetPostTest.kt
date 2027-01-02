package com.fileapex.data.bulletin

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Posting several files at once on a real database: all of them or none, as one set. */
class BulletinFileSetPostTest {
    private val dir: File = Files.createTempDirectory("fileapex-set-post").toFile()
    private val database: FileApexDatabase = Room.databaseBuilder<FileApexDatabase>(File(dir, "set.db").absolutePath)
        .setDriver(BundledSQLiteDriver()).build()
    private val repository = BulletinBoardRepository(database)

    @After
    fun tearDown() {
        database.close()
        dir.deleteRecursively()
    }

    private fun file(name: String) = BulletinPostFile(File(dir, name).apply { writeText(name) }.absolutePath, name)

    private fun metaOf(message: MessageEntity) = repository.decodeFileMetadata(message)!!

    private suspend fun stored() = database.messageDao().getActiveOnce()

    @Test
    fun severalFilesAreOneSetInTheirOrderWithTheCaptionOnTheFirst() = runBlocking {
        val posts = repository.ingestLocalFiles(listOf(file("b.txt"), file("a.txt"), file("c.txt")), "Trip")
        val sets = posts.map { BulletinFileSets.of(metaOf(it))!! }
        assertEquals(1, sets.map { it.id }.distinct().size)
        assertEquals(listOf(0, 1, 2), sets.map { it.index })
        assertEquals(listOf(3, 3, 3), sets.map { it.count })
        assertEquals(posts.map { it.id }, sets.map { BulletinFileSets.memberId(it.id, it.index) })
        assertEquals(listOf("b.txt", "a.txt", "c.txt"), posts.map { metaOf(it).fileName })
        assertEquals(listOf("Trip", "", ""), posts.map { it.toNoteRecord().content })
        assertTrue("an older version sorts them by time", posts.zipWithNext().all { (a, b) -> a.timestamp < b.timestamp })
        assertEquals(posts.map { it.id }.toSet(), stored().map { it.id }.toSet())
    }

    @Test
    fun oneFileIsAPlainPost() = runBlocking {
        val post = repository.ingestLocalFiles(listOf(file("a.txt")), "Hi", messageId = "msg-1").single()
        assertEquals("msg-1", post.id)
        assertFalse(post.content.contains("setId"))
    }

    @Test
    fun theSameFileTwiceIsPostedOnce() = runBlocking {
        val a = file("a.txt")
        assertEquals(1, repository.ingestLocalFiles(listOf(a, a)).size)
    }

    @Test
    fun aMissingFileOrAFolderPostsNothingAtAll() = runBlocking {
        val gone = BulletinPostFile(File(dir, "gone.txt").absolutePath, "gone.txt")
        val folder = BulletinPostFile(File(dir, "folder").apply { mkdirs() }.absolutePath, "folder")
        assertTrue(runCatching { repository.ingestLocalFiles(listOf(file("a.txt"), gone)) }.isFailure)
        assertTrue(runCatching { repository.ingestLocalFiles(listOf(file("a.txt"), folder)) }.isFailure)
        assertTrue(stored().isEmpty())
    }

    @Test
    fun moreFilesThanASetHoldsPostsNothingAndSaysHowMany() = runBlocking {
        val files = (0..BulletinFileSets.MAX_FILES).map { file("f$it.txt") }
        val error = runCatching { repository.ingestLocalFiles(files) }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!, error.message!!.contains(BulletinFileSets.MAX_FILES.toString()))
        assertTrue(stored().isEmpty())
        assertEquals(BulletinFileSets.MAX_FILES, repository.ingestLocalFiles(files.dropLast(1)).size)
    }

    @Test
    fun anAppUpdateIsNeverPartOfASet() = runBlocking {
        val apk = file("FileApex-v0.25.0.apk")
        assertTrue(com.fileapex.update.BulletinApkUpdatePolicy.matchesAutoUpdateApk(apk.fileName))
        val posts = repository.ingestLocalFiles(listOf(file("a.txt"), apk, file("b.txt")), "New build")
        assertNull(BulletinFileSets.of(metaOf(posts.single { metaOf(it).fileName == apk.fileName })))
        assertEquals(listOf(2, 2), posts.mapNotNull { BulletinFileSets.of(metaOf(it))?.count })
        assertEquals("New build", posts.first().toNoteRecord().content)
        assertEquals(1, posts.count { it.toNoteRecord().content.isNotEmpty() })
    }

    @Test
    fun aDeletedSetStaysAwayWhenTheRestOfItArrivesLater() = runBlocking {
        val posts = repository.ingestLocalFiles(listOf(file("a.txt"), file("b.txt"), file("c.txt")))
        val late = posts[2]
        database.messageDao().deleteAllMessages()
        posts.take(2).forEach { database.messageDao().upsert(it) }
        val ids = repository.fileSetIds(posts[0].id)
        assertEquals(posts.map { it.id }.toSet(), ids.toSet())
        ids.forEach { repository.deleteMessage(it) }
        assertTrue(repository.isTombstoned(late.id))
        assertTrue(stored().isEmpty())
    }
}
