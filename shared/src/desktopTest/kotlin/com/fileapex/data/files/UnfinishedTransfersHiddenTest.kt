package com.fileapex.data.files

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class UnfinishedTransfersHiddenTest {
    private val dir: File = Files.createTempDirectory("fileapex-unfinished").toFile()

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    @Test
    fun aTransferStillArrivingIsNotListedAsAFile() {
        listOf("done.bin", "big.bin.id.fileapex-segpart", "big.bin.id.fileapex-segpart.fileapex-ranges", "a.txt.fileapex-part").forEach { File(dir, it).writeText("x") }
        assertEquals(listOf("done.bin"), LocalFileRepository().listDirectory(dir.path).getOrThrow().files.map { it.name })
        assertEquals("a folder row counts what opening it shows", 1, FolderItemCounts().count(dir.path, 1L, includeHidden = false))
    }

    @Test
    fun showHiddenFilesShowsThem() {
        File(dir, "big.bin.id.fileapex-segpart").writeText("x")
        assertEquals(1, LocalFileRepository().listDirectory(dir.path, includeHidden = true).getOrThrow().files.size)
    }
}
