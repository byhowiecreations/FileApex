package com.fileapex.ui.explorer

import com.fileapex.domain.model.MediaFacts
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.AppLocale
import com.fileapex.platform.LocalFileDetails
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/** Get Info says what an item is in words, and never shows a path that means nothing to the owner. */
class ItemInfoTest {
    private val day = 1_790_000_000_000L
    private var before = AppLocale.EN
    private val shot = RemoteFileItem(
        "IMG_2925.PNG", "/var/mobile/x/PhotosLibrary/Screenshots/53E697DD_L0_001/IMG_2925.PNG", 1_800_000L, day, false, "image/png",
        MediaFacts(widthPx = 1206, heightPx = 2622)
    )

    @Before fun english() {
        before = AppI18n.locale
        AppI18n.setLocale(AppLocale.EN)
    }

    @After fun restore() = AppI18n.setLocale(before)

    private fun rows(item: RemoteFileItem, details: LocalFileDetails? = null, album: String? = null) =
        ItemInfo.rows(item, details, album).associate { it.label to it.value }

    @Test fun aScreenshotOfAnIphoneIsDescribedInWords() {
        val rows = ItemInfo.rows(shot, null, "Screenshots")
        assertEquals(listOf("Kind", "Size", "Created", "Dimensions"), rows.map { it.label })
        assertEquals("PNG image", rows[0].value)
        assertEquals(ExplorerItemLabels.modified(day, compact = false), rows[2].value)
        assertEquals("1206 × 2622", rows[3].value)
    }

    @Test fun aVideoAlsoShowsItsLength() {
        val video = shot.copy(name = "IMG_1.MOV", mimeType = "video/quicktime", media = MediaFacts(1920, 1080, 65_000L))
        assertEquals("MOV video", rows(video, album = "Videos")["Kind"])
        assertEquals("1:05", rows(video, album = "Videos")["Length"])
    }

    @Test fun anOrdinaryFileShowsWhenItChangedAndWhatThisDeviceCanRead() {
        val file = RemoteFileItem("song.mp3", "/m/song.mp3", 10L, day, false, "audio/mpeg")
        val rows = rows(file, LocalFileDetails(createdEpochMs = day - 90_000_000L, widthPx = null, heightPx = null, durationMs = 9_000L))
        assertEquals("MP3 audio", rows["Kind"])
        assertEquals(setOf("Kind", "Size", "Created", "Modified", "Length"), rows.keys)
        assertEquals("ZIP file", rows(file.copy(name = "a.zip", mimeType = "application/zip"))["Kind"])
        assertEquals("File", rows(file.copy(name = "README", mimeType = ""))["Kind"])
    }

    @Test fun createdIsLeftOutWhereItRepeatsTheModifiedTime() {
        val file = RemoteFileItem("a.txt", "/a.txt", 10L, day, false, "text/plain")
        assertFalse("Created" in rows(file, LocalFileDetails(day, null, null, null)))
    }

    @Test fun aFolderShowsNoSizeAndAnUnknownDateIsLeftOut() {
        val folder = RemoteFileItem("Docs", "/Docs", 0L, 0L, true, "inode/directory")
        assertEquals(mapOf("Kind" to "Folder"), rows(folder))
    }

    @Test fun aPictureNamesItsAlbumAndAFileItsPath() {
        assertEquals("Media › Screenshots", ItemInfo.place(shot, "Screenshots"))
        assertEquals("Media", ItemInfo.place(shot, ""))
        assertEquals("/a.txt", ItemInfo.place(shot.copy(absolutePath = "/a.txt"), null))
    }

    @Test fun anItemWithoutPictureFactsSendsNothingAboutThem() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        assertFalse("media" in json.encodeToString(shot.copy(media = null)))
        assertEquals(shot, json.decodeFromString<RemoteFileItem>(json.encodeToString(shot)))
    }
}
