package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeFalse
import org.junit.Test

/** A folder the app may not read is an error, so that neither this device nor a paired one calls it empty. */
class UnreadableFolderScanTest {
    private val folder: File = Files.createTempDirectory("fileapex-unreadable").toFile()

    @After
    fun remove() {
        folder.setReadable(true)
        folder.deleteRecursively()
    }

    @Test
    fun aFolderThatMayNotBeReadIsNotAnEmptyFolder() {
        File(folder, "a.txt").writeText("x")
        folder.setReadable(false)
        assumeFalse("this user may read everything", folder.canRead())
        assertThrows(FolderUnreadableException::class.java) { fastScanDirectory(folder.absolutePath) }
    }

    @Test
    fun aFolderWithNothingInItIsStillListed() {
        val (folders, files) = fastScanDirectory(folder.absolutePath)
        assertEquals(0, folders.size + files.size)
    }
}
