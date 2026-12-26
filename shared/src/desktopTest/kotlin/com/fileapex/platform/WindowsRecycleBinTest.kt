package com.fileapex.platform

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The recycle bin keeps each item as `$R...` with a small `$I...` file that says where it was and when it went. */
class WindowsRecycleBinTest {
    @get:Rule val tmp = TemporaryFolder()

    private val bin by lazy { tmp.newFolder("bin") }
    private val mine by lazy { File(bin, "S-1-5-21-1001").apply { mkdirs() } }
    private val docs by lazy { tmp.newFolder("docs") }
    private val undo by lazy { WindowsRecycleBin { bin } }

    /** Written as Windows 10 and 11 do; version 1 is Windows 7 and 8. */
    private fun index(path: String, deletedAtMs: Long, version: Long = 2): ByteArray {
        val name = (path.replace('/', '\\') + "\u0000").toByteArray(Charsets.UTF_16LE)
        val length = if (version == 2L) 28 + name.size else 24 + 520
        return ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN).putLong(version).putLong(4).putLong((deletedAtMs + 11_644_473_600_000) * 10_000)
            .apply { if (version == 2L) putInt(name.size / 2) }.put(name).array()
    }

    private fun recycle(file: File, id: String, at: Long = System.currentTimeMillis(), version: Long = 2) {
        File(mine, "\$I$id").writeBytes(index(file.path, at, version))
        check(file.renameTo(File(mine, "\$R$id")))
    }

    @Test fun filesAndFoldersReturnAndTheBinForgetsThem() {
        val file = File(docs, "a.txt").apply { writeText("mine") }
        val old = File(docs, "b.txt").apply { writeText("seven") }
        val folder = File(docs, "f").apply { mkdirs(); resolve("in.txt").writeText("in") }
        val after = undo.prepare(listOf(file.path, folder.path, old.path))
        recycle(file, "AAAAAA.txt")
        recycle(folder, "BBBBBB")
        recycle(old, "CCCCCC.txt", version = 1)
        after()!!.putBack()
        assertEquals("mine", file.readText())
        assertEquals("seven", old.readText())
        assertEquals("in", folder.resolve("in.txt").readText())
        assertEquals(emptyList<String>(), mine.list()!!.toList())
    }

    @Test fun anOlderItemOfTheSameNameStaysInTheBin() {
        val file = File(docs, "a.txt").apply { writeText("old") }
        recycle(file, "OLDOLD.txt", at = System.currentTimeMillis() - 60_000)
        file.writeText("new")
        val after = undo.prepare(listOf(file.path))
        recycle(file, "NEWNEW.txt")
        after()!!.putBack()
        assertEquals("new", file.readText())
        assertEquals("old", File(mine, "\$ROLDOLD.txt").readText())
        assertTrue(File(mine, "\$IOLDOLD.txt").exists())
    }

    @Test fun nothingIsOfferedForAnItemThatDidNotReachTheBin() {
        val file = File(docs, "a.txt").apply { writeText("old") }
        recycle(file, "OLDOLD.txt", at = System.currentTimeMillis() - 60_000)
        file.writeText("too large for the bin, so Windows deleted it")
        val after = undo.prepare(listOf(file.path))
        file.delete()
        assertNull("the older one is not what was deleted", after())
        assertNull(WindowsRecycleBin { null }.prepare(listOf(file.path))())
    }

    @Test fun aPlaceTakenInTheMeantimeAndDamagedEntriesAreNoTrouble() {
        File(mine, "\$IBROKEN.txt").writeBytes(ByteArray(10))
        File(mine, "\$IHUGE.txt").writeBytes(ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).putLong(2).putLong(1).putLong(1).putInt(Int.MAX_VALUE).array())
        val file = File(docs, "a.txt").apply { writeText("first") }
        val after = undo.prepare(listOf(file.path))
        recycle(file, "AAAAAA.txt")
        file.writeText("second")
        after()!!.putBack()
        assertEquals("second", file.readText())
        assertEquals("first", File(docs, "a (1).txt").readText())
        assertFalse(File(mine, "\$RAAAAAA.txt").exists())
    }
}
