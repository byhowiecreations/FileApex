package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.mkdirs
import com.fileapex.io.parentFile
import com.fileapex.io.path
import com.fileapex.io.tempDirectory
import com.fileapex.io.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AppleDirectoryScanTest {
    private val root = File(tempDirectory(), "fa-scan-${kotlin.random.Random.nextLong().toString(16).removePrefix("-")}")

    init { root.mkdirs() }

    @AfterTest fun clean() { deleteTree(root.path) }

    private fun file(relative: String, text: String = "x") = File(root, relative).also { it.parentFile?.mkdirs(); it.writeText(text) }

    @Test fun foldersAndFilesComeSeparatelySortedIgnoringCase() {
        file("b.TXT"); file("A.txt"); file("zdir/inner.txt"); file("Adir/inner.txt")
        val (dirs, files) = fastScanDirectory(root.path, includeHidden = false)
        assertEquals(listOf("Adir", "zdir"), dirs.map { it.name })
        assertEquals(listOf("A.txt", "b.TXT"), files.map { it.name })
        assertTrue(dirs.all { it.isDirectory && it.sizeBytes == 0L && it.mimeType == "inode/directory" })
        assertEquals("text/plain", files.first().mimeType)
        assertEquals(File(root, "A.txt").path, files.first().absolutePath)
    }

    @Test fun sizeAndModifiedTimeAreFilled() {
        file("sized.bin", "12345")
        val item = fastScanDirectory(root.path, false).second.single()
        assertEquals(5L, item.sizeBytes)
        assertTrue(item.lastModified > 0L)
    }

    @Test fun hiddenDotEntriesAreSkippedUnlessAsked() {
        file(".secret"); file("shown.txt")
        assertEquals(listOf("shown.txt"), fastScanDirectory(root.path, false).second.map { it.name })
        assertEquals(listOf(".secret", "shown.txt"), fastScanDirectory(root.path, true).second.map { it.name })
    }

    @Test fun aMissingPathOrAFileIsAnErrorNotAnEmptyList() {
        assertFailsWith<IllegalStateException> { fastScanDirectory(File(root, "nope").path, false) }
        assertFailsWith<IllegalStateException> { fastScanDirectory(file("f.txt").path, false) }
    }
}
