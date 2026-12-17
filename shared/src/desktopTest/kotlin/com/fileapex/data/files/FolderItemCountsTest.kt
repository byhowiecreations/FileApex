package com.fileapex.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FolderItemCountsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun countsWhatTheFolderShows() {
        val dir = tmp.newFolder("d")
        File(dir, "a.txt").writeText("a")
        File(dir, "Sub").mkdirs()
        File(dir, ".hidden").writeText("h")
        val counts = FolderItemCounts()
        assertEquals(2, counts.count(dir.path, dir.lastModified(), includeHidden = false))
        assertEquals(3, counts.count(dir.path, dir.lastModified(), includeHidden = true))
        assertNull(counts.count(File(dir, "missing").path, 0L, includeHidden = false))
    }

    @Test fun aFolderIsCountedAgainOnlyWhenItChanged() {
        val dir = tmp.newFolder("d")
        File(dir, "a.txt").writeText("a")
        val counts = FolderItemCounts()
        assertEquals(1, counts.count(dir.path, 1_000L, includeHidden = false))
        File(dir, "b.txt").writeText("b")
        assertEquals(1, counts.count(dir.path, 1_000L, includeHidden = false))
        assertEquals(2, counts.count(dir.path, 2_000L, includeHidden = false))
    }

    @Test fun theCacheStaysBoundedAndKeepsOneEntryPerFolder() {
        val counts = FolderItemCounts(capacity = 2)
        val first = tmp.newFolder("a")
        counts.count(first.path, 1L, includeHidden = false)
        counts.count(first.path, 2L, includeHidden = false)
        assertEquals(1, counts.cachedEntries())
        counts.count(tmp.newFolder("b").path, 1L, includeHidden = false)
        counts.count(tmp.newFolder("c").path, 1L, includeHidden = false)
        assertEquals(2, counts.cachedEntries())
    }
}
