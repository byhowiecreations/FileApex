package com.fileapex.platform

import org.junit.Test
import org.junit.Assert.assertEquals

class StorageAnalysisTest {
    private fun file(path: String, size: Long, modified: Long = 1_000L) =
        StorageFileEntry(path, path.substringAfterLast('/'), size, modified, "")

    @Test
    fun duplicatesRequireMatchingContentNotJustSize() {
        val files = listOf(
            file("/r/a.bin", 100_000), file("/r/b.bin", 100_000), file("/r/c.bin", 100_000), file("/r/tiny", 10)
        )
        val content = mapOf("/r/a.bin" to "x", "/r/b.bin" to "x", "/r/c.bin" to "y")
        val groups = findDuplicateGroups(files, { path, _ -> content[path] ?: path })
        assertEquals(1, groups.size)
        assertEquals(listOf("/r/a.bin", "/r/b.bin"), groups.single().files.map { it.path })
        assertEquals(100_000L, groups.single().wastedBytes)
    }

    @Test
    fun prefixMatchWithDifferentTailIsNotADuplicate() {
        val files = listOf(file("/r/a", 200_000), file("/r/b", 200_000))
        val groups = findDuplicateGroups(files, { path, max -> if (max < 0) path else "same-head" })
        assertEquals(0, groups.size)
    }

    @Test
    fun folderUsagesRollUpToParents() {
        val files = listOf(file("/r/a/x", 10), file("/r/a/b/y", 5), file("/r/c/z", 1))
        val usages = folderUsages(files, "/r")
        assertEquals(15L, usages.getValue("/r/a").bytes)
        assertEquals(5L, usages.getValue("/r/a/b").bytes)
        assertEquals(listOf("/r/a", "/r/c"), childFolders(usages, "/r").map { it.path })
    }

    @Test
    fun staleFilesRespectKindAndAge() {
        val day = 86_400_000L
        val now = 400 * day
        val files = listOf(
            file("/s/Pictures/Screenshots/old.png", 5, now - 100 * day),
            file("/s/Pictures/Screenshots/new.png", 9, now - 2 * day),
            file("/s/Download/old.zip", 7, now - 200 * day),
        )
        assertEquals(listOf("old.png"), staleFiles(files, CleanupKind.Screenshots, 30, now).map { it.name })
        assertEquals(listOf("old.zip"), staleFiles(files, CleanupKind.Downloads, 90, now).map { it.name })
    }

    @Test fun aJustReceivedFileWithAnOldDateIsRecentAndNotOffered() {
        val day = 86_400_000L
        val now = 400 * day
        val received = StorageFileEntry("/s/Download/a.zip", "a.zip", 5, now - 300 * day, "", arrivedMillis = now - day)
        assertEquals(listOf("a.zip"), recentFiles(listOf(received), now).map { it.name })
        assertEquals(emptyList<StorageFileEntry>(), staleFiles(listOf(received), CleanupKind.Downloads, 90, now))
    }

    @Test fun ofCopiesWithTheSameDateTheOneThatWasHereFirstIsTheOldest() {
        fun copy(path: String, arrived: Long) = StorageFileEntry(path, path, 100_000, 1_000L, "", arrivedMillis = arrived)
        val group = findDuplicateGroups(listOf(copy("/r/received", 9_000L), copy("/r/original", 2_000L)), { _, _ -> "same" }).single()
        assertEquals(listOf("/r/original", "/r/received"), group.files.map { it.path })
    }

    @Test fun recentFilesAreTheNewestWithinTheLastMonth() {
        val day = 86_400_000L
        val now = 100 * day
        val files = listOf(
            file("/s/old.pdf", 1, now - 40 * day),
            file("/s/b.jpg", 1, now - 2 * day),
            file("/s/a.jpg", 1, now - day),
            file("/s/c.mp4", 1, now - 3 * day),
            file("/s/unknown.bin", 1, 0L)
        )
        assertEquals(listOf("a.jpg", "b.jpg", "c.mp4"), recentFiles(files, now).map { it.name })
        assertEquals(listOf("a.jpg", "b.jpg"), recentFiles(files, now, limit = 2).map { it.name })
    }
}
