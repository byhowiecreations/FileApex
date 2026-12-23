package com.fileapex.data.bulletin

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.platform.PhotosAssetInfo
import com.fileapex.ui.notesAttachmentIsImage
import com.fileapex.util.Base64Std
import com.fileapex.util.sha256Hex
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Bulletin post whose file is an iPhone Photos item keeps the item's library id, never a copy or a cache path. */
class BulletinPhotosAttachmentTest {
    private val dir: File = Files.createTempDirectory("fileapex-photos-post").toFile().also { it.deleteOnExit() }

    private fun open(): FileApexDatabase =
        Room.databaseBuilder<FileApexDatabase>(File(dir, "fileapex-" + System.nanoTime() + ".db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .build()

    private val photo = PhotosAssetInfo(id = "8F1A-77/L0/001", fileName = "IMG_0042.HEIC", sizeBytes = 999L, isImage = true)
    private val jpeg = byteArrayOf(1, 2, 3, 4)

    private suspend fun metaOf(item: PhotosAssetInfo, chunks: List<String>, preview: ByteArray? = jpeg): BulletinFileMetadata =
        BulletinPhotosItem.metadata(
            item = item,
            originNode = "iphone",
            read = { id, onChunk ->
                assertEquals(item.id, id)
                chunks.forEach { onChunk(it.encodeToByteArray()) }
            },
            previewJpeg = { _, _, _ -> preview }
        )

    @Test
    fun theFileIsHashedAndCountedWhileItStreamsAndOnlyTheLibraryIdIsKept() = runBlocking {
        val meta = metaOf(photo, listOf("ab", "cd", "ef"))
        assertEquals(sha256Hex("abcdef".encodeToByteArray()), meta.sha256)
        assertEquals(6L, meta.sizeBytes)
        assertEquals("IMG_0042.HEIC", meta.fileName)
        assertEquals("iphone", meta.originNode)
        assertEquals(photo.id, meta.photosAssetId)
        assertNull(meta.localPath)
        assertArrayEquals(jpeg, Base64Std.decode(meta.previewBase64!!))
    }

    @Test
    fun aVideoGetsNoPicturePreview() = runBlocking {
        val meta = metaOf(photo.copy(fileName = "IMG_0043.MOV", isImage = false), listOf("v"))
        assertNull(meta.previewBase64)
    }

    @Test
    fun aPictureWithoutAPreviewStillPosts() = runBlocking {
        val meta = metaOf(photo, listOf("x"), preview = null)
        assertNull(meta.previewBase64)
        assertEquals(photo.id, meta.photosAssetId)
    }

    @Test
    fun theLibraryIdNeverLeavesThisDeviceAndNoPeerCanSetOne() {
        val repository = BulletinBoardRepository(open())
        val content = "Look\n" + BulletinFileContent.json.encodeToString(
            BulletinFileMetadata.serializer(),
            BulletinFileMetadata("IMG_0042.HEIC", 6L, "abc", "iphone", localPath = null, photosAssetId = photo.id)
        )
        val sent = BulletinFileContent.decode(repository.stripRemoteLocalPath(content, BulletinContentType.IMAGE_PREVIEW))!!
        assertNull(sent.photosAssetId)
        val arrived = BulletinFileContent.decode(repository.stripMissingLocalPath(content, BulletinContentType.IMAGE_PREVIEW))!!
        assertNull(arrived.photosAssetId)
    }

    @Test
    fun aPostComingBackFromAPeerKeepsTheStoredLibraryId() {
        fun message(meta: BulletinFileMetadata) = MessageEntity(
            "m1", "iphone", "iPhone",
            BulletinFileContent.json.encodeToString(BulletinFileMetadata.serializer(), meta),
            BulletinContentType.IMAGE_PREVIEW, 1000L
        )
        val stored = message(BulletinFileMetadata("IMG_0042.HEIC", 6L, "abc", "iphone", photosAssetId = photo.id))
        val echoed = message(BulletinFileMetadata("IMG_0042.HEIC", 6L, "abc", "iphone"))
        assertEquals(photo.id, BulletinFileContent.decode(BulletinFileContent.keepStoredPath(stored, echoed))!!.photosAssetId)
    }

    @Test
    fun onlyThisDevicesOwnPostIsServedFromItsPhotosLibrary() {
        val photosMeta = BulletinFileMetadata("IMG_0042.HEIC", 6L, "abc", "iphone", photosAssetId = photo.id)
        assertEquals(BulletinAttachmentSource.PhotosItem(photo.id), BulletinAttachmentSource.of("iphone", photosMeta, selfId = "iphone"))
        assertNull(BulletinAttachmentSource.of("honor", photosMeta.copy(originNode = "honor"), selfId = "iphone"))
        val fileMeta = BulletinFileMetadata("a.txt", 1L, "abc", "iphone", localPath = "/files/a.txt")
        assertEquals(BulletinAttachmentSource.LocalFile("/files/a.txt"), BulletinAttachmentSource.of("iphone", fileMeta, selfId = "iphone"))
        assertNull(BulletinAttachmentSource.of("iphone", BulletinFileMetadata("a.txt", 1L, "abc", "iphone"), selfId = "iphone"))
    }

    @Test
    fun anIphoneOriginalWithAnUpperCaseNameIsAPicture() {
        assertTrue(notesAttachmentIsImage("IMG_0042.HEIC"))
        assertTrue(notesAttachmentIsImage("IMG_0042.JPG"))
        assertFalse(notesAttachmentIsImage("IMG_0043.MOV"))
    }
}
