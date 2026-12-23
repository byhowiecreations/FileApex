package com.fileapex.data.bulletin

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.seal.FieldSealer
import com.fileapex.data.db.seal.SealingSqliteDriver
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The whole board can arrive again (a lost cursor). Posts this device already holds are not new, so nothing about them changes. */
class BulletinRepeatedBackfillTest {
    private val file = File(Files.createTempDirectory("fileapex-repeat").toFile().also { it.deleteOnExit() }, "board.db")
    private val key = ByteArray(FieldSealer.KEY_BYTES) { it.toByte() }

    private fun open(): FileApexDatabase = Room.databaseBuilder<FileApexDatabase>(file.absolutePath)
        .setDriver(SealingSqliteDriver(BundledSQLiteDriver(), { FieldSealer(key) })).build()

    private fun photo(path: String?) = "a caption\n" + BulletinFileContent.json.encodeToString(
        BulletinFileMetadata.serializer(), BulletinFileMetadata(fileName = "a.jpg", sizeBytes = 5, sha256 = "ab", originNode = "devA", localPath = path)
    )

    private fun post(id: String, type: Int, content: String) = MessageEntity(id, "devA", "Desk", content, type, 1000L)

    private fun arriving() = listOf(
        post("text", BulletinContentType.TEXT, "hello"),
        post("file", BulletinContentType.FILE_METADATA, photo(null)),
        post("image", BulletinContentType.IMAGE_PREVIEW, photo(null))
    )

    @Test
    fun theSameBoardArrivingAgainAfterARestartLeavesEveryRowAsItWas() = runBlocking {
        val first = open()
        first.transactionDao().ingestSyncBatch(arriving(), emptyList(), ProcessedPacketEntity("p1", 1L))
        first.messageDao().upsert(first.messageDao().getById("image")!!.copy(content = photo("/tmp/kept.jpg")))
        val before = first.messageDao().getChangedSince(0L).sortedBy { it.id }
        first.close()
        val second = open()
        second.transactionDao().ingestSyncBatch(arriving(), emptyList(), ProcessedPacketEntity("p2", 2L))
        assertEquals(before, second.messageDao().getChangedSince(0L).sortedBy { it.id })
        second.close()
    }
}
