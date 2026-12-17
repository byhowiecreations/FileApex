package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalFolderOpsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun aNewFolderIsCreatedInTheCurrentFolder() {
        val parent = tmp.newFolder("p")
        val made = createLocalFolder(parent.path, "  Holiday  ")
        assertEquals(File(parent, "Holiday").path, made)
        assertTrue(File(made).isDirectory)
    }

    @Test fun anExistingOrInvalidNameIsRefused() {
        val parent = tmp.newFolder("p")
        File(parent, "Taken").mkdirs()
        listOf("Taken", "", "  ", "a/b", "a\\b", ".", "..").forEach { name ->
            val failed = runCatching { createLocalFolder(parent.path, name) }.isFailure
            assertTrue("'$name' should be refused", failed)
        }
        assertFalse(File(parent, "a").exists())
    }

    @Test fun aMoveCanLandUnderAnotherName() {
        val src = File(tmp.newFolder("s"), "a.txt").apply { writeText("x") }
        val dest = tmp.newFolder("d")
        File(dest, "a.txt").writeText("old")
        moveLocalEntryInto(src.path, dest.path, "a (1).txt")
        assertEquals("x", File(dest, "a (1).txt").readText())
        assertEquals("old", File(dest, "a.txt").readText())
        assertFalse(src.exists())
    }
}
