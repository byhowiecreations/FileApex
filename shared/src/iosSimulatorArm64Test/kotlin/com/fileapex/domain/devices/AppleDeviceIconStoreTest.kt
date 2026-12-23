package com.fileapex.domain.devices

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.fileapex.io.File
import com.fileapex.io.listFiles
import com.fileapex.io.name
import com.fileapex.io.path
import com.fileapex.io.readText
import com.fileapex.io.tempDirectory
import com.fileapex.platform.deleteTree
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleDeviceIconStoreTest {
    private val directory = File(tempDirectory(), "fa-icons-${kotlin.random.Random.nextLong().toString(16).removePrefix("-")}")

    @AfterTest fun clean() { deleteTree(directory.path) }

    private fun sample() = Bitmap().also {
        it.allocPixels(ImageInfo.makeS32(32, 24, ColorAlphaType.PREMUL)); it.erase(0xFF228833.toInt())
    }.let { Image.makeFromBitmap(it).toComposeImageBitmap() }

    @Test fun anIconIsSavedSealedReadBackAndRemoved() = runBlocking<Unit> {
        val store = SealedFileDeviceIconStore(directory)
        assertNull(store.get("fx-a"))
        assertTrue(store.save("fx-a", sample()))
        val files = assertNotNull(directory.listFiles())
        assertEquals(1, files.size)
        assertTrue(!files.single().name.contains("fx-a"), "the id names the file")
        assertTrue(!files.single().readText().startsWith("iVBOR"), "the icon is stored as plain PNG text")
        val fresh = SealedFileDeviceIconStore(directory)
        val back = assertNotNull(fresh.get("fx-a"))
        assertEquals(32, back.width)
        val versionBefore = fresh.version.value
        fresh.remove("fx-a")
        assertNull(fresh.get("fx-a"))
        assertTrue(fresh.version.value > versionBefore)
    }
}
