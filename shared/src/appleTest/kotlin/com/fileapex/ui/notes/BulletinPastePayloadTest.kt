package com.fileapex.ui.notes

import com.fileapex.io.File
import com.fileapex.io.exists
import com.fileapex.io.length
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.io.tempDirectory
import com.fileapex.platform.defaultDownloadsDir
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BulletinPastePayloadTest {
    private val cache = File(NSTemporaryDirectory() + NSUUID().UUIDString).also { it.mkdirs() }

    @Test fun aCopiedPictureIsSavedAsAFileAndWinsOverText() {
        val payload = pastePayloadOf(text = "caption", imageBytes = byteArrayOf(1, 2, 3), folder = cache)
        val files = assertIs<BulletinPastePayload.Files>(payload)
        val saved = File(files.paths.single())
        assertTrue(saved.exists())
        assertEquals(3L, saved.length())
        assertTrue(saved.path.endsWith(".png"))
    }

    @Test fun textAloneIsPastedAsText() {
        assertEquals(BulletinPastePayload.Text("hello"), pastePayloadOf("hello", null, cache))
    }

    @Test fun blankTextAndNoPictureIsNothingToPaste() {
        assertEquals(BulletinPastePayload.Empty, pastePayloadOf("   ", null, cache))
        assertEquals(BulletinPastePayload.Empty, pastePayloadOf(null, ByteArray(0), cache))
    }

    /** A post keeps the path of its attachment for good, and iOS empties the temporary folder whenever it likes. */
    @Test fun aPastedPictureIsKeptOutsideTheTemporaryFolder() {
        assertEquals(defaultDownloadsDir(), bulletinPasteFolder().path)
        assertFalse(bulletinPasteFolder().path.startsWith(tempDirectory().path))
    }

    @Test fun twoPicturesPastedInARowAreTwoFiles() {
        val paths = List(2) { assertIs<BulletinPastePayload.Files>(pastePayloadOf(null, byteArrayOf(1), cache)).paths.single() }
        assertEquals(2, paths.toSet().size)
    }
}
