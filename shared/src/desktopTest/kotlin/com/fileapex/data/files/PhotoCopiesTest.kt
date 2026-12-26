package com.fileapex.data.files

import com.fileapex.platform.jpegOrientation
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A photo leaves without what the camera wrote into it, looks the same, and a type that cannot be cleaned is refused. */
class PhotoCopiesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun photo(name: String, bytes: ByteArray) = File(temp.root, name).apply { writeBytes(bytes) }

    private fun refused(name: String, bytes: ByteArray) =
        runCatching { PhotoCopies.cleaned(photo(name, bytes)) }.exceptionOrNull() is PhotoNotCleanedException

    private fun indexOf(bytes: ByteArray, part: ByteArray) = String(bytes, Charsets.ISO_8859_1).indexOf(String(part, Charsets.ISO_8859_1))

    @Test fun aJpegLosesItsDetailsAndKeepsPictureColoursAndRotation() {
        for (progressive in listOf(false, true)) {
            val original = TestPhotos.jpegWithDetails(progressive)
            val file = photo("beach.jpg", original)
            val copy = checkNotNull(PhotoCopies.cleaned(file))
            val bytes = copy.readBytes()
            assertEquals("beach.jpg", copy.name)
            assertFalse(TestPhotos.hasDetails(bytes))
            assertEquals(TestPhotos.pixels(TestPhotos.plainJpeg(progressive)), TestPhotos.pixels(bytes))
            assertEquals(6, jpegOrientation(bytes))
            assertTrue("the colour profile stays", indexOf(bytes, TestPhotos.iccProfile) > 0)
            assertArrayEquals("the original is untouched", original, file.readBytes())
            PhotoCopies.discard(copy)
            assertFalse(copy.exists())
            assertFalse(checkNotNull(copy.parentFile).exists())
        }
    }

    @Test fun aPngLosesItsDetailsAndKeepsThePicture() {
        val copy = checkNotNull(PhotoCopies.cleaned(photo("shot.png", TestPhotos.pngWithDetails())))
        val bytes = copy.readBytes()
        assertFalse(TestPhotos.hasDetails(bytes))
        assertEquals(TestPhotos.pixels(TestPhotos.plainPng()), TestPhotos.pixels(bytes))
        assertTrue(indexOf(bytes, "gAMA".toByteArray()) > 0)
        PhotoCopies.discard(copy)
    }

    @Test fun nothingIsCopiedWhenThereIsNothingToRemove() {
        assertNull(PhotoCopies.cleaned(photo("plain.jpg", TestPhotos.plainJpeg())))
        assertNull(PhotoCopies.cleaned(photo("plain.png", TestPhotos.plainPng())))
        assertNull(PhotoCopies.cleaned(photo("notes.txt", "SECRETPLACE".toByteArray())))
        assertNull(PhotoCopies.cleaned(photo("clip.mp4", "\u0000\u0000\u0000\u0018ftypmp42isommp42".toByteArray())))
        assertNull(PhotoCopies.cleaned(photo("empty.txt", ByteArray(0))))
    }

    @Test fun theContentDecidesNotTheName() {
        assertFalse(TestPhotos.hasDetails(checkNotNull(PhotoCopies.cleaned(photo("photo.bin", TestPhotos.jpegWithDetails()))).also { it.deleteOnExit() }.readBytes()))
        assertTrue(refused("really-heic.jpg", TestPhotos.heic()))
    }

    @Test fun aPhotoThatCannotBeCleanedIsRefused() {
        assertTrue(refused("a.heic", TestPhotos.heic()))
        assertTrue(refused("a.webp", "RIFF\u0000\u0000\u0000\u0000WEBPVP8X".toByteArray()))
        assertTrue(refused("a.dng", "II*\u0000aaaaaaaaaaaa".toByteArray(Charsets.ISO_8859_1)))
        assertTrue(refused("a.raf", "FUJIFILMCCD-RAW ".toByteArray()))
        assertTrue(refused("odd.jpg", "not a picture".toByteArray()))
        val jpeg = TestPhotos.jpegWithDetails()
        assertTrue("cut inside its details", refused("cut.jpg", jpeg.copyOf(60)))
        assertTrue("cut inside a chunk", refused("cut.png", TestPhotos.pngWithDetails().copyOf(400)))
    }
}
