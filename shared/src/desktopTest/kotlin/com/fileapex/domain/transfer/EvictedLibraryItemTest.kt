package com.fileapex.domain.transfer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.network.FileApexClient
import com.fileapex.platform.PhotosAssetInfo
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The iPhone keeps few exported pictures, so one of a long list may have left the disk again when its turn to be sent comes. */
class EvictedLibraryItemTest {
    @get:Rule val temp = TemporaryFolder()

    private val photo by lazy { File(temp.root, "photos/IMG_0001.HEIC") }
    private val export: suspend (String) -> Unit = { path ->
        if (path == photo.path) photo.apply { parentFile.mkdirs() }.writeText("picture")
    }
    private val client = FileApexClient(localDeviceId = { "phone" })
    private fun source() = MultiCopySource.Local(photo.name, 9L, photo.path, false, photo.name)

    /** The clipboard is shared by the whole app, so what is left in it lands in the next test that pastes. */
    @After fun emptyClipboard() = TransferClipboard.clear()

    @Test
    fun theCheckBeforeASendLetsAnItemOfTheLibraryPass() {
        val checked = listOf<MultiCopySource>(source()).verifiedFromDisk { PhotosAssetInfo("id1", photo.name, 7L, isImage = true) }
        assertEquals(listOf(7L), checked.map { it.sizeBytes })
        assertTrue(runCatching { listOf<MultiCopySource>(source()).verifiedFromDisk { null } }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun theSendExportsItAgain() = runBlocking {
        val here = File(temp.newFolder("inbox"), photo.name)
        val result = MultiCopyBroadcastEngine(client, prepareLocalFile = export)
            .broadcast(listOf(source()), listOf(MultiCopyDestination.LocalDevice("me", "me", here.path))).single()
        assertEquals(emptyMap<String, String>(), result.failures)
        assertEquals("picture", here.readText())
    }

    @Test
    fun aPastedItemIsExportedFirst() = runBlocking {
        val service = FileTransferService(client = client, prepareLocalFile = export)
        val item = RemoteFileItem(photo.name, photo.path, 7L, 0L, false, "image/heic")
        service.copyLocalFiles(LocalIdentity(deviceId = "phone", deviceName = "Phone", rootPath = temp.root.path, sharePort = 1), listOf(item), "")
        val landed = service.pasteIntoLocal(temp.newFolder("paste").path).single()
        assertEquals("picture", File(landed).readText())
    }

    /** The Drive client cannot run in a test; the upload reads the file by path, so it has to hold it like every other send. */
    @Test
    fun theDriveUploadHoldsTheFileItReads() {
        val sender = File("src/commonMain/kotlin/com/fileapex/cloud/drive/DriveRelaySender.kt").readText()
        assertTrue(Regex("""withLocalFile\(sources\[index]\.absolutePath\)""").containsMatchIn(sender))
    }
}
