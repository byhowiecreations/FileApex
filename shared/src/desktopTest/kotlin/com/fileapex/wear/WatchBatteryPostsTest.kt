package com.fileapex.wear

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.bulletin.BulletinBoardRepository
import com.fileapex.data.bulletin.BulletinContentType
import com.fileapex.data.bulletin.BulletinMessageKind
import com.fileapex.data.bulletin.BulletinUnread
import com.fileapex.data.bulletin.MessageEntity
import com.fileapex.data.bulletin.ingestComposed
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.wear.link.WatchBattery
import com.fileapex.wear.link.WearLink
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBatteryPostsTest {
    private val dir: File = Files.createTempDirectory("fileapex-watch").toFile().also { it.deleteOnExit() }
    private val db = Room.databaseBuilder<FileApexDatabase>(File(dir, "board.db").absolutePath).setDriver(BundledSQLiteDriver()).build()
    private val repository = BulletinBoardRepository(db)
    private var sent = 0
    private val posts = WatchBatteryPosts(
        repository = repository,
        post = { id, text, watch -> sent++; repository.ingestComposed(text, null, null, id, watch) },
        takeBack = { repository.deleteMessage(it) }
    )

    @After
    fun close() = db.close()

    private suspend fun board(): List<MessageEntity> = repository.messages.first()
    private fun low(cycle: Long = 7, level: Int = 15, name: String = "Pixel Watch") = WatchBattery(true, level, name, cycle)
    private fun charged(cycle: Long = 7) = WatchBattery(false, 20, "Pixel Watch", cycle)

    @Test
    fun aLowWatchMakesOnePostThatNamesIt() = runBlocking {
        repeat(3) { posts.apply("node1", low()) }
        val post = board().single()
        assertEquals("Pixel Watch: the battery level is 15%.", post.content)
        assertEquals("the post must not look like the phone's", "Pixel Watch", post.senderName)
        assertTrue(WearLink.isWatchPost(post.id))
        assertEquals(1, sent)
    }

    @Test
    fun theSameStateTwiceAtOnceStillMakesOnePost() = runBlocking {
        List(8) { async(kotlinx.coroutines.Dispatchers.Default) { posts.apply("node1", low()) } }.awaitAll()
        assertEquals(1, sent)
    }

    @Test
    fun chargingTheWatchRemovesItsPost() = runBlocking {
        posts.apply("node1", low())
        posts.apply("node1", charged())
        assertTrue(board().isEmpty())
        posts.apply("node1", low())
        assertTrue("a late copy of the old state must not bring it back", board().isEmpty())
    }

    @Test
    fun chargingThePhoneKeepsTheWatchPostAndTheOtherWayAround() = runBlocking {
        val self = loadLocalIdentity().deviceId
        repository.ingestLocalBatteryAlert(14)
        posts.apply("node1", low())
        repository.applyRetractByKind(self, BulletinContentType.BATTERY_LOW, 99)
        assertEquals(listOf("Pixel Watch: the battery level is 15%."), board().map { it.content })

        repository.ingestLocalBatteryAlert(13)
        posts.apply("node1", charged())
        assertEquals(listOf(BulletinContentType.BATTERY_LOW), board().map { it.contentType })
    }

    @Test
    fun noNameLetsAnotherVersionTakeTheWatchPostForThePhones() = runBlocking {
        listOf("The battery level is", "the battery is low on", "", "  ", "The battery is low.").forEachIndexed { index, name ->
            posts.apply("node$index", low(name = name))
        }
        board().forEach { assertFalse(it.content, BulletinMessageKind.matchesRetract(it.contentType, it.content, BulletinContentType.BATTERY_LOW)) }
        assertEquals(5, board().size)
    }

    @Test
    fun aLowWatchDoesNotReplaceThePhoneInTheBatteryLine() = runBlocking {
        repository.ingestLocalBatteryAlert(14)
        posts.apply("node1", low())
        val alert = BulletinUnread.batteryLow(board(), selfId = "another device").single()
        assertEquals(14, alert.levelAtReport)
    }

    @Test
    fun aPostTheOwnerDeletedStaysDeleted() = runBlocking {
        posts.apply("node1", low())
        repository.deleteMessage(board().single().id)
        posts.apply("node1", low())
        assertTrue(board().isEmpty())
    }

    @Test
    fun aChargeThePhoneMissedStillClearsTheOldPost() = runBlocking {
        posts.apply("node1", low(cycle = 7))
        posts.apply("node1", low(cycle = 8, level = 14))
        assertEquals(listOf("Pixel Watch: the battery level is 14%."), board().map { it.content })
    }

    @Test
    fun twoWatchesDoNotTouchEachOther() = runBlocking {
        posts.apply("node1", low())
        posts.apply("node12", low(name = "Galaxy Watch"))
        posts.apply("node1", charged())
        assertEquals(listOf("Galaxy Watch: the battery level is 15%."), board().map { it.content })
    }

    @Test
    fun aLongOrBrokenNameIsCutToOneShortLine() = runBlocking {
        posts.apply("node1", low(name = "A\nB" + "x".repeat(500)))
        val text = board().single().content
        assertFalse(text.contains('\n'))
        assertTrue(text.length < 90)
    }
}
