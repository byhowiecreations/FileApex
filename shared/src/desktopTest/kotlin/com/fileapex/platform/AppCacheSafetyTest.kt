package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Paths that look like they are inside a cache folder but are not, and links that lead out of one. */
class AppCacheSafetyTest {
    private val base: File = Files.createTempDirectory("fileapex-app-cache").toFile()
    private val root = File(base, "Caches").apply { mkdirs() }

    @After
    fun tearDown() {
        base.deleteRecursively()
    }

    private fun write(path: String) = File(base, path).apply { parentFile.mkdirs(); writeText("data") }

    @Test
    fun nothingOutsideTheCacheRootIsTouchedNorTheRootItself() {
        val cached = write("Caches/app/blob")
        val document = write("Documents/letter.txt")
        val lookalike = write("CachesBackup/blob")
        val outcome = clearDesktopCacheDirectories(
            listOf(
                root.absolutePath,
                File(base, "Documents").absolutePath,
                File(base, "CachesBackup").absolutePath,
                File(root, "../Documents").path,
            ),
            listOf(root)
        )
        assertEquals(0, outcome.clearedEntries)
        assertTrue(cached.exists() && document.exists() && lookalike.exists())
    }

    @Test
    fun linksAreRemovedWithoutFollowingThem() {
        val document = write("Documents/letter.txt")
        File(root, "app").mkdirs()
        Files.createSymbolicLink(File(root, "app/link").toPath(), File(base, "Documents").toPath())
        Files.createSymbolicLink(File(root, "linked").toPath(), File(base, "Documents").toPath())
        clearDesktopCacheDirectories(listOf(File(root, "app").absolutePath, File(root, "linked").absolutePath), listOf(root))
        assertTrue(document.exists())
        assertFalse(File(root, "app/link").exists())
    }
}
