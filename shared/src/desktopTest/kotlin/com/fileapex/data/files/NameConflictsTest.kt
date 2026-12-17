package com.fileapex.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NameConflictsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun onlyNamesAlreadyInTheFolderClash() {
        val dir = tmp.newFolder("dest")
        File(dir, "a.txt").writeText("old")
        File(dir, "Docs").mkdirs()
        assertEquals(listOf("a.txt", "Docs"), NameConflicts.clashes(dir.path, listOf("a.txt", "b.txt", "Docs")))
    }

    @Test fun eachChoiceLandsWhereItShould() {
        val dir = tmp.newFolder("dest")
        File(dir, "a.txt").writeText("old")
        assertEquals(File(dir, "b.txt").path, NameConflicts.landingPath(dir.path, "b.txt", null))
        assertNull(NameConflicts.landingPath(dir.path, "a.txt", NameConflictChoice.Skip))
        assertEquals(File(dir, "a (1).txt").path, NameConflicts.landingPath(dir.path, "a.txt", NameConflictChoice.KeepBoth))
        // Replace lands beside the old one first so nothing is lost until the new copy is complete.
        assertEquals(File(dir, "a (1).txt").path, NameConflicts.landingPath(dir.path, "a.txt", NameConflictChoice.Replace))
        assertEquals(
            File(dir, "a (2).txt").path,
            NameConflicts.landingPath(dir.path, "a.txt", NameConflictChoice.KeepBoth, reserved = setOf(File(dir, "a (1).txt").path))
        )
    }

    @Test fun replacingTrashesTheOldItemOnlyOnceTheNewOneIsInPlace() {
        val dir = tmp.newFolder("dest")
        val old = File(dir, "a.txt").apply { writeText("old") }
        val landed = File(dir, "a (1).txt").apply { writeText("new") }
        val trashed = mutableListOf<String>()
        NameConflicts.finishReplace(landed.path, old.path) { paths ->
            assertTrue(landed.exists())
            paths.forEach { trashed += it; File(it).delete() }
        }
        assertEquals(listOf(old.path), trashed)
        assertEquals("new", File(dir, "a.txt").readText())
        assertFalse(landed.exists())
    }

    @Test fun aReplaceThatLandedOnItsOwnNameNeedsNoSwap() {
        val dir = tmp.newFolder("dest")
        val only = File(dir, "a.txt").apply { writeText("new") }
        NameConflicts.finishReplace(only.path, only.path) { error("nothing to trash") }
        assertEquals("new", only.readText())
    }
}
