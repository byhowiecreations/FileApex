package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.createTempFile
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.mkdirs
import com.fileapex.io.parentFile
import com.fileapex.io.path
import com.fileapex.io.readText
import com.fileapex.io.tempDirectory
import com.fileapex.io.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleLocalFileOpsTest {
    private val root = File(tempDirectory(), "fa-local-ops-${kotlin.random.Random.nextLong().toString(16).removePrefix("-")}")

    init { root.mkdirs() }

    @AfterTest fun clean() { deleteTree(root.path) }

    private fun file(relative: String, text: String): File = File(root, relative).also { it.parentFile?.mkdirs(); it.writeText(text) }

    @Test fun renameKeepsTheFolderAndRefusesATakenOrInvalidName() {
        val a = file("a.txt", "A"); file("b.txt", "B")
        val renamed = renameLocalEntry(a.path, "c.txt")
        assertEquals(File(root, "c.txt").path, renamed)
        assertTrue(File(renamed).exists()); assertFalse(a.exists())
        assertFailsWith<IllegalStateException> { renameLocalEntry(renamed, "b.txt") }
        listOf("", "  ", ".", "..", "x/y", "x\\y").forEach { bad -> assertFailsWith<IllegalStateException> { renameLocalEntry(renamed, bad) } }
        assertEquals("A", File(renamed).readText())
    }

    @Test fun createFolderRefusesATakenName() {
        val made = createLocalFolder(root.path, " New ")
        assertEquals(File(root, "New").path, made)
        assertTrue(File(made).isDirectory)
        assertFailsWith<IllegalStateException> { createLocalFolder(root.path, "New") }
    }

    @Test fun copyWalksFoldersAndNeverOverwrites() {
        file("src/one.txt", "1"); file("src/sub/two.txt", "22")
        File(root, "dest").mkdirs()
        copyLocalEntryInto(File(root, "src").path, File(root, "dest").path)
        assertEquals("22", File(root, "dest/src/sub/two.txt").readText())
        assertTrue(File(root, "src/one.txt").exists())
        assertFailsWith<IllegalStateException> { copyLocalEntryInto(File(root, "src").path, File(root, "dest").path) }
    }

    @Test fun moveVerifiesAndRemovesTheSourceAndRefusesIntoItself() {
        file("m/a.txt", "x"); File(root, "target").mkdirs()
        moveLocalEntryInto(File(root, "m").path, File(root, "target").path)
        assertTrue(File(root, "target/m/a.txt").exists()); assertFalse(File(root, "m").exists())
        file("n/deep/f.txt", "y")
        assertFailsWith<IllegalStateException> { moveLocalEntryInto(File(root, "n").path, File(root, "n/deep").path) }
        assertTrue(File(root, "n/deep/f.txt").exists())
        file("clash/a.txt", "1"); file("target/clash/a.txt", "2")
        assertFailsWith<IllegalStateException> { moveLocalEntryInto(File(root, "clash").path, File(root, "target").path) }
        assertEquals("1", File(root, "clash/a.txt").readText())
    }

    @Test fun moveUnderANewNameWorks() {
        file("p.txt", "p"); File(root, "t").mkdirs()
        moveLocalEntryInto(File(root, "p.txt").path, File(root, "t").path, "q.txt")
        assertEquals("p", File(root, "t/q.txt").readText())
    }

    @Test fun measureCountsFilesFoldersAndBytes() {
        file("s/a", "123"); file("s/d/b", "45")
        val size = measureLocalEntries(listOf(File(root, "s").path))
        assertEquals(LocalEntriesSize(files = 2, folders = 2, bytes = 5), size)
    }

    @Test fun detailsAreNullForAMissingPathAndCarryTheCreationTimeOtherwise() {
        assertNull(readLocalFileDetails(File(root, "nope").path))
        val details = assertNotNull(readLocalFileDetails(file("d.txt", "z").path))
        assertTrue((details.createdEpochMs ?: 0L) > 0L)
        assertNull(details.widthPx)
    }
}
