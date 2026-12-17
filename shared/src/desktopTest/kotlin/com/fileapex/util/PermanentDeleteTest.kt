package com.fileapex.util

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The delete offered when the trash cannot take an item removes exactly the chosen items and never follows a link out of them. */
class PermanentDeleteTest {
    private lateinit var base: File

    @Before fun setUp() { base = Files.createTempDirectory("fileapex-permdel").toFile() }
    @After fun tearDown() { base.deleteRecursively() }

    @Test fun aFileAndAFolderWithContentsAreRemoved() {
        val file = File(base, "a.txt").also { it.writeText("x") }
        val folder = File(base, "Docs/deep").also { it.mkdirs() }.also { File(it, "b.txt").writeText("y") }
        PermanentDelete.run(listOf(file.absolutePath, File(base, "Docs").absolutePath))
        assertFalse(file.exists())
        assertFalse(File(base, "Docs").exists())
        assertTrue(base.exists())
        assertFalse(folder.exists())
    }

    @Test fun aMissingItemIsNotAnError() {
        PermanentDelete.run(listOf(File(base, "gone.txt").absolutePath))
    }

    @Test fun aLinkIsRemovedButWhatItPointsToIsKept() {
        val outside = File(base, "outside").also { it.mkdirs() }.also { File(it, "keep.txt").writeText("k") }
        val inside = File(base, "inside").also { it.mkdirs() }
        val link = File(inside, "link")
        try {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        } catch (unsupported: Exception) {
            assumeTrue("links not allowed here", false)
        }
        PermanentDelete.run(listOf(inside.absolutePath))
        assertFalse(inside.exists())
        assertEquals("k", File(outside, "keep.txt").readText())
    }

    @Test fun anItemThatCannotBeRemovedFailsLoudly() {
        val file = File(base, "locked").also { it.mkdirs() }.also { File(it, "x").writeText("x") }
        file.setWritable(false)
        assumeTrue("running as a user that ignores permissions", !File(file, "x").canWrite() || !file.canWrite())
        val failed = runCatching { PermanentDelete.run(listOf(file.absolutePath)) }.isFailure
        file.setWritable(true)
        assertTrue(failed)
    }
}
