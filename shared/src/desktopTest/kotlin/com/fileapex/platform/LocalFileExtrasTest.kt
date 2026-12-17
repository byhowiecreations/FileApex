package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO

class LocalFileExtrasTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun anImageReportsItsSizeAndAFileItsCreationTime() {
        val png = File(tmp.root, "p.png")
        ImageIO.write(BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "png", png)
        val details = readLocalFileDetails(png.path)!!
        assertEquals(3, details.widthPx)
        assertEquals(2, details.heightPx)
        assertTrue((details.createdEpochMs ?: 0L) > 0L)

        val text = File(tmp.root, "a.txt").apply { writeText("x") }
        val plain = readLocalFileDetails(text.path)!!
        assertNull(plain.widthPx)
        assertNull(plain.durationMs)
        assertNull(readLocalFileDetails(File(tmp.root, "missing").path))
    }

    @Test fun severalItemsGoIntoOneArchiveUnderAFreeName() {
        val dir = tmp.newFolder("d")
        val a = File(dir, "a.txt").apply { writeText("a") }
        val docs = File(dir, "Docs").apply { mkdirs() }
        File(docs, "x.txt").writeText("x")
        File(dir, "Archive.zip").writeText("taken")

        val zip = zipLocalEntries(listOf(a.path, docs.path), dir.path, "Archive")
        assertEquals(File(dir, "Archive (1).zip").path, zip)
        val names = ZipFile(zip).use { file -> file.entries().toList().map { it.name }.sorted() }
        assertEquals(listOf("Docs/x.txt", "a.txt"), names)
    }

    @Test fun selectionSizeCountsFilesFoldersAndBytes() {
        val dir = tmp.newFolder("d")
        val a = File(dir, "a.txt").apply { writeText("12345") }
        val docs = File(dir, "Docs").apply { mkdirs() }
        File(docs, "x.txt").writeText("123")
        File(docs, "Inner").mkdirs()
        val size = measureLocalEntries(listOf(a.path, docs.path))
        assertEquals(LocalEntriesSize(files = 2, folders = 2, bytes = 8), size)
    }
}
