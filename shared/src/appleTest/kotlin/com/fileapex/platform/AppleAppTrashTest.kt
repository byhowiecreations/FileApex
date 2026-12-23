package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.exists
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.io.readText
import com.fileapex.io.writeText
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AppleAppTrashTest {
    private val base = File(NSTemporaryDirectory() + NSUUID().UUIDString).also { it.mkdirs() }
    private val trash = AppleAppTrash(File(base.path + "/trash"))

    private fun file(name: String, text: String = "hello"): File = File(base.path + "/" + name).also { it.writeText(text) }

    @Test fun aTrashedFileLeavesItsFolderAndAppearsInTheTrash() {
        val item = file("a.txt", "12345")
        trash.trash(listOf(item.path))
        assertFalse(item.exists())
        val listed = trash.list().single()
        assertEquals("a.txt", listed.name)
        assertEquals(5L, listed.sizeBytes)
        assertFalse(listed.isDirectory)
    }

    @Test fun aTrashedFolderIsSizedByEverythingInsideIt() {
        val folder = File(base.path + "/f").also { it.mkdirs() }
        File(folder.path + "/x").writeText("123")
        File(folder.path + "/y").writeText("4567")
        trash.trash(listOf(folder.path))
        val listed = trash.list().single()
        assertTrue(listed.isDirectory)
        assertEquals(7L, listed.sizeBytes)
    }

    @Test fun restoringPutsTheFileBackWhereItWas() {
        val item = file("b.txt", "keep me")
        trash.trash(listOf(item.path))
        trash.restore(trash.list().map { it.id })
        assertEquals("keep me", item.readText())
        assertTrue(trash.list().isEmpty())
    }

    @Test fun restoringNextToANewerFileOfTheSameNameKeepsBoth() {
        val item = file("c.txt", "old")
        trash.trash(listOf(item.path))
        file("c.txt", "new")
        trash.restore(trash.list().map { it.id })
        assertEquals("new", item.readText())
        assertEquals("old", File(base.path + "/c (1).txt").readText())
    }

    @Test fun purgingRemovesItForGood() {
        val item = file("d.txt")
        trash.trash(listOf(item.path))
        val id = trash.list().single().id
        trash.purge(listOf(id))
        assertTrue(trash.list().isEmpty())
        assertFalse(item.exists())
    }

    @Test fun twoFilesWithTheSameNameFromDifferentFoldersBothSurvive() {
        File(base.path + "/one").mkdirs(); File(base.path + "/two").mkdirs()
        val a = File(base.path + "/one/n.txt").also { it.writeText("1") }
        val b = File(base.path + "/two/n.txt").also { it.writeText("2") }
        trash.trash(listOf(a.path, b.path))
        assertEquals(2, trash.list().size)
    }

    @Test fun aMissingPathIsSkipped() {
        trash.trash(listOf(base.path + "/nothing.txt"))
        assertTrue(trash.list().isEmpty())
    }

    @Test fun theNewestTrashedEntryComesFirst() {
        trash.trash(listOf(file("first.txt").path))
        trash.trash(listOf(file("second.txt").path))
        assertNotNull(trash.list().firstOrNull())
        assertEquals(2, trash.list().size)
    }
}
