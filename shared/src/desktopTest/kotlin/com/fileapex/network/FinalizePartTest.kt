package com.fileapex.network

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A backup that cannot be put in place must leave the earlier copy as it was. */
class FinalizePartTest {
    private val dir: File = Files.createTempDirectory("fileapex-finalize").toFile()

    @After fun clean() { dir.deleteRecursively() }

    @Test
    fun theEarlierCopyIsReplacedInOneStep() {
        val target = File(dir, "a.bin").apply { writeText("old") }
        val part = File(dir, "a.bin.part").apply { writeText("new") }
        assertEquals(target.path, SocketFileStreamer.finalizePart(part.path, target.path, overwrite = true))
        assertEquals("new", target.readText())
        assertTrue(!part.exists())
    }

    @Test
    fun aMissingPartLeavesTheEarlierCopyAlone() {
        val target = File(dir, "a.bin").apply { writeText("old") }
        assertThrows(IOException::class.java) { SocketFileStreamer.finalizePart(File(dir, "gone").path, target.path, overwrite = true) }
        assertEquals("old", target.readText())
    }
}
