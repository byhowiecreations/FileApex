package com.fileapex.domain.share

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shared text and links travel as a small text file, which every platform can open. */
class ShareTextFileTest {
    private val dir: File = Files.createTempDirectory("fileapex-share-text").toFile()

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun write(text: String, title: String? = null) = ShareTextFile.write(dir.path, title, text)?.let(::File)

    @Test
    fun textIsNamedAfterItsFirstLineAndKeptAsItIs() {
        val file = write("Shopping list\nmilk\nñandú 🥚")!!
        assertEquals("Shopping list.txt", file.name)
        assertEquals("Shopping list\nmilk\nñandú 🥚", file.readText())
    }

    @Test
    fun aLinkIsNamedAfterItsPageOrElseItsSite() {
        assertEquals("A page _ two.txt", write("https://example.com/a?b=1", "A page / two")!!.name)
        assertEquals("example.com.txt", write("https://example.com/a?b=1")!!.name)
    }

    @Test
    fun aHostileNameStaysInsideTheFolder() {
        val file = write("x", "../../etc/passwd")!!
        assertEquals(dir.canonicalFile, file.canonicalFile.parentFile)
        assertTrue(write("y", "z".repeat(500))!!.name.length <= 64)
    }

    @Test
    fun textWithoutAUsableNameStillGetsOne() {
        assertEquals("Shared text.txt", write("...\n")!!.name)
    }

    @Test
    fun blankTextIsNothingToSend() {
        assertNull(write("  \n"))
    }
}
