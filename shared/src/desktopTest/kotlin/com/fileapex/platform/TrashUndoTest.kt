package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Only what was just trashed comes back, to where it was, also when the trash gave it another name. */
class TrashUndoTest {
    @get:Rule val tmp = TemporaryFolder()

    private val trash by lazy { File(tmp.root, "Trash/files").apply { mkdirs() } }
    private val info by lazy { File(tmp.root, "Trash/info").apply { mkdirs() } }
    private val undo by lazy { SystemTrashUndo { listOf(trash) } }

    private fun toTrash(file: File, name: String) {
        check(file.renameTo(File(trash, name)))
        File(info, "$name.trashinfo").writeText("[Trash Info]")
    }

    @Test fun aRenamedFileAndAFolderReturnAndTheTrashForgetsThem() {
        val file = File(tmp.root, "docs/a.txt").apply { parentFile.mkdirs(); writeText("mine") }
        val folder = File(tmp.root, "docs/f").apply { mkdirs(); resolve("in.txt").writeText("in") }
        File(trash, "a.txt").writeText("trashed long ago")
        File(info, "a.txt.trashinfo").writeText("old")
        val after = undo.prepare(listOf(file.path, folder.path))
        toTrash(file, "a 2.txt")
        toTrash(folder, "f")

        after()!!.putBack()
        assertEquals("mine", file.readText())
        assertEquals("in", folder.resolve("in.txt").readText())
        assertEquals("trashed long ago", File(trash, "a.txt").readText())
        assertEquals(listOf("a.txt.trashinfo"), info.list()!!.toList())
    }

    @Test fun aPlaceTakenInTheMeantimeIsNeverOverwritten() {
        val file = File(tmp.root, "a.txt").apply { writeText("first") }
        val after = undo.prepare(listOf(file.path))
        toTrash(file, "a.txt")
        file.writeText("second")
        after()!!.putBack()
        assertEquals("second", file.readText())
        assertEquals("first", File(tmp.root, "a (1).txt").readText())
    }

    @Test fun nothingIsOfferedWhenAnItemIsNotFoundInTheTrash() {
        val a = File(tmp.root, "a.txt").apply { writeText("a") }
        val b = File(tmp.root, "b.txt").apply { writeText("b") }
        val after = undo.prepare(listOf(a.path, b.path))
        toTrash(a, "a.txt")
        b.delete()
        assertNull(after())
    }

    @Test fun theIndexedTrashGivesBackTheNewestEntryOfEachPath() {
        fun entry(id: String, at: Long, path: String?) = TrashedEntry(id, "n", 1, at, path, false)
        val entries = listOf(entry("old", 1, "/d/a"), entry("new", 5, "/d/a"), entry("b", 4, "/d/b"), entry("x", 9, "/d/x"), entry("?", 9, null))
        val restored = mutableListOf<List<String>>()
        val offer = indexedTrashUndo(listOf("/d/a", "/d/b"), { entries }, { restored += it })()
        assertNotNull(offer)
        assertTrue(restored.isEmpty())
        offer!!.putBack()
        assertEquals(listOf(listOf("new", "b")), restored)
        assertNull(indexedTrashUndo(listOf("/d/a", "/d/missing"), { entries }, { })())
    }

    @Test fun theSystemTrashIsLookedForOnTheSameDrive() {
        val home = File("/Users/me")
        assertEquals(listOf(File("/Users/me/.Trash")), SystemTrashFolders.of(File("/"), home, mac = true, uid = 501))
        assertEquals(listOf(File("/Volumes/USB/.Trashes/501")), SystemTrashFolders.of(File("/Volumes/USB"), home, mac = true, uid = 501))
        val linux = SystemTrashFolders.of(File("/mnt/usb"), File("/home/me"), mac = false, uid = 1000)
        assertTrue(File("/mnt/usb/.Trash-1000/files") in linux && File("/mnt/usb/.Trash/1000/files") in linux)
        assertFalse(linux.isEmpty())
        assertTrue(File("/home/me/.local/share/Trash/files") in linux)
    }
}
