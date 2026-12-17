package com.fileapex.ui.explorer

import com.fileapex.domain.model.RemoteFileItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under a name: files show size and date, folders show their date instead of a size. */
class ExplorerItemLabelsTest {
    private val file = RemoteFileItem("a.txt", "/d/a.txt", 1_500L, 1L, false, "text/plain")
    private val folder = RemoteFileItem("Docs", "/d/Docs", 0L, 1L, true, "inode/directory")

    @Test fun aFileShowsSizeThenDate() {
        assertEquals("1.5 KB · Today 2:02 PM", ExplorerItemLabels.subtitle(file, "1.5 KB", "Today 2:02 PM", "Folder"))
    }

    @Test fun aFileWithoutADateShowsOnlyItsSize() {
        assertEquals("1.5 KB", ExplorerItemLabels.subtitle(file, "1.5 KB", "", "Folder"))
    }

    @Test fun aFolderShowsItsDateAndNeverASize() {
        assertEquals("Today 2:02 PM", ExplorerItemLabels.subtitle(folder, "0 B", "Today 2:02 PM", "Folder"))
    }

    @Test fun aFolderWithoutADateSaysFolder() {
        assertEquals("Folder", ExplorerItemLabels.subtitle(folder, "0 B", "", "Folder"))
    }

    @Test fun detailsListOnlyWhatIsKnown() {
        val details = com.fileapex.platform.LocalFileDetails(createdEpochMs = null, widthPx = 4032, heightPx = 3024, durationMs = 3_725_000)
        assertEquals("4032 × 3024", ExplorerItemLabels.dimensions(details))
        assertEquals("1:02:05", ExplorerItemLabels.duration(details.durationMs!!))
        assertEquals("0:09", ExplorerItemLabels.duration(9_400))
        assertEquals(null, ExplorerItemLabels.dimensions(details.copy(widthPx = null)))
    }

    @Test fun aFolderShowsHowManyItemsItHolds() {
        val dir = RemoteFileItem("Camera", "/d/Camera", 0, 1, true, "")
        assertEquals("3 items · Today 9:00 AM", ExplorerItemLabels.subtitle(dir, "", "Today 9:00 AM", "Folder", itemCount = 3))
        assertEquals("1 item", ExplorerItemLabels.subtitle(dir, "", "", "Folder", itemCount = 1))
        assertEquals("Today 9:00 AM", ExplorerItemLabels.subtitle(dir, "", "Today 9:00 AM", "Folder", itemCount = null))
    }
}
