package com.fileapex.network

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rename and move asked for by another device: names are checked, nothing is overwritten, nothing leaves the item's own tree. */
class RemoteFileManageTest {
    private val root = Files.createTempDirectory("fa96-manage").toFile()

    @After fun cleanUp() { root.deleteRecursively() }

    private fun file(vararg parts: String, text: String = "x") =
        File(root, parts.joinToString("/")).also { it.parentFile.mkdirs(); it.writeText(text) }

    @Test fun renameChangesOnlyTheName() {
        val a = file("a.txt")
        assertEquals(RemoteFileManage.Outcome.Done, RemoteFileManage.rename(a.path, "b.txt"))
        assertTrue(File(root, "b.txt").exists())
        assertFalse(a.exists())
    }

    @Test fun renameRefusesNamesThatCouldLeaveTheFolder() {
        val a = file("a.txt")
        listOf("", "  ", ".", "..", "../x.txt", "sub/x.txt", "sub\\x.txt").forEach { name ->
            assertEquals(name, RemoteFileManage.Outcome.InvalidName, RemoteFileManage.rename(a.path, name))
        }
        assertTrue(a.exists())
        assertEquals(listOf("a.txt"), root.list()!!.toList())
    }

    @Test fun renameNeverOverwritesAnExistingName() {
        val a = file("a.txt", text = "one")
        val b = file("b.txt", text = "two")
        assertEquals(RemoteFileManage.Outcome.Exists, RemoteFileManage.rename(a.path, "b.txt"))
        assertEquals("one", a.readText())
        assertEquals("two", b.readText())
    }

    @Test fun renamingAMissingItemSaysSo() {
        assertEquals(RemoteFileManage.Outcome.NotFound, RemoteFileManage.rename(File(root, "gone.txt").path, "b.txt"))
    }

    @Test fun moveGoesIntoAnExistingFolderUnderTheSameName() {
        val a = file("a.txt")
        File(root, "dest").mkdirs()
        assertEquals(RemoteFileManage.Outcome.Done, RemoteFileManage.move(a.path, File(root, "dest").path))
        assertTrue(File(root, "dest/a.txt").exists())
        assertFalse(a.exists())
    }

    @Test fun moveNeverOverwritesAndKeepsTheSource() {
        val a = file("a.txt", text = "one")
        file("dest", "a.txt", text = "two")
        assertEquals(RemoteFileManage.Outcome.Exists, RemoteFileManage.move(a.path, File(root, "dest").path))
        assertEquals("one", a.readText())
        assertEquals("two", File(root, "dest/a.txt").readText())
    }

    @Test fun moveNeedsTheDestinationFolderToExist() {
        val a = file("a.txt")
        assertEquals(RemoteFileManage.Outcome.NotFound, RemoteFileManage.move(a.path, File(root, "nowhere").path))
        assertFalse(File(root, "nowhere").exists())
        assertTrue(a.exists())
    }

    @Test fun aFolderCannotMoveIntoItself() {
        file("dir", "inner", "f.txt")
        assertEquals(RemoteFileManage.Outcome.IntoItself, RemoteFileManage.move(File(root, "dir").path, File(root, "dir/inner").path))
        assertTrue(File(root, "dir/inner/f.txt").exists())
    }

    @Test fun movingIntoAFileIsNotAFolderMove() {
        val a = file("a.txt")
        val other = file("b.txt")
        assertEquals(RemoteFileManage.Outcome.NotFound, RemoteFileManage.move(a.path, other.path))
    }

    @Test fun renameTellsWhichFolderChangedSoItsListingIsNotServedStale() {
        val a = file("sub", "a.txt")
        val changed = mutableListOf<List<String>>()
        RemoteFileManage.rename(a.path, "b.txt") { changed += it }
        assertEquals(listOf(listOf(File(root, "sub").path)), changed)
    }

    @Test fun moveTellsBothTheSourceAndTheDestinationFolder() {
        val a = file("from", "a.txt")
        File(root, "to").mkdirs()
        val changed = mutableListOf<List<String>>()
        RemoteFileManage.move(a.path, File(root, "to").path) { changed += it }
        assertEquals(listOf(listOf(File(root, "from").path, File(root, "to").path)), changed)
    }

    @Test fun nothingIsReportedWhenNothingChanged() {
        val a = file("a.txt")
        file("b.txt")
        val changed = mutableListOf<List<String>>()
        RemoteFileManage.rename(a.path, "b.txt") { changed += it }
        RemoteFileManage.rename(a.path, "../x") { changed += it }
        assertTrue(changed.isEmpty())
    }

    private fun dest(name: String = "dest") = File(root, name).also { it.mkdirs() }

    @Test fun keepBothLandsUnderAFreeNameAndLeavesTheExistingItemAlone() {
        val a = file("a.txt", text = "one")
        file("dest", "a.txt", text = "two")
        val outcome = RemoteFileManage.move(a.path, dest().path, RemoteFileManage.Conflict.KeepBoth)
        assertEquals(RemoteFileManage.Outcome.Done, outcome)
        assertEquals("two", File(root, "dest/a.txt").readText())
        assertEquals("one", File(root, "dest/a (1).txt").readText())
        assertFalse(a.exists())
    }

    @Test fun replaceSwapsTheSourceInAndTrashesTheOldItemAfterItLanded() {
        val a = file("a.txt", text = "one")
        val old = file("dest", "a.txt", text = "two")
        val trashed = mutableListOf<List<String>>()
        val outcome = RemoteFileManage.move(a.path, dest().path, RemoteFileManage.Conflict.Replace, trash = { paths ->
            assertEquals("one", File(root, "dest/a (1).txt").readText())
            trashed += paths
            paths.forEach { File(it).delete() }
        })
        assertEquals(RemoteFileManage.Outcome.Done, outcome)
        assertEquals(listOf(listOf(old.path)), trashed)
        assertEquals("one", File(root, "dest/a.txt").readText())
        assertFalse(File(root, "dest/a (1).txt").exists())
        assertFalse(a.exists())
    }

    @Test fun replaceNeverCostsTheOldItemWhenItsTrashFails() {
        val a = file("a.txt", text = "one")
        file("dest", "a.txt", text = "two")
        val outcome = RemoteFileManage.move(a.path, dest().path, RemoteFileManage.Conflict.Replace, trash = { error("no trash") })
        assertEquals(RemoteFileManage.Outcome.TrashUnavailable, outcome)
        assertEquals("two", File(root, "dest/a.txt").readText())
        assertEquals("one", File(root, "dest/a (1).txt").readText())
    }

    @Test fun withoutAClashEveryChoiceJustMoves() {
        RemoteFileManage.Conflict.values().forEach { conflict ->
            val a = file("a.txt")
            val target = dest("d-$conflict")
            assertEquals(RemoteFileManage.Outcome.Done, RemoteFileManage.move(a.path, target.path, conflict, trash = { error("not needed") }))
            assertTrue(File(target, "a.txt").exists())
        }
    }

    @Test fun theChoiceIsReadFromTheRequestAndAnythingUnknownRefuses() {
        assertEquals(RemoteFileManage.Conflict.Replace, RemoteFileManage.Conflict.parse("replace"))
        assertEquals(RemoteFileManage.Conflict.KeepBoth, RemoteFileManage.Conflict.parse("keepBoth"))
        assertEquals(RemoteFileManage.Conflict.Refuse, RemoteFileManage.Conflict.parse(null))
        assertEquals(RemoteFileManage.Conflict.Refuse, RemoteFileManage.Conflict.parse("overwrite"))
    }

    @Test fun aKeepBothMoveReportsBothFolders() {
        val a = file("from", "a.txt")
        file("to", "a.txt")
        val changed = mutableListOf<List<String>>()
        RemoteFileManage.move(a.path, File(root, "to").path, RemoteFileManage.Conflict.KeepBoth) { changed += it }
        assertEquals(listOf(listOf(File(root, "from").path, File(root, "to").path)), changed)
    }
}
