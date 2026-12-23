package com.fileapex.network

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** A sender that gave up, or came back under a new id, never finishes its old part. */
class AbandonedPartsTest {
    private val dir: File = Files.createTempDirectory("fileapex-parts").toFile()
    private val now = 1_800_000_000_000L

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun file(name: String, ageHours: Long) = File(dir, name).apply {
        writeText("x")
        setLastModified(now - ageHours * 3_600_000L)
    }

    private fun left() = dir.list()!!.sorted()

    @Test
    fun onlyPartsNobodyTouchedForADayAreRemoved() {
        file("big.bin.old.fileapex-segpart", 30)
        file("big.bin.old.fileapex-segpart.fileapex-ranges", 30)
        file("note.txt.old.fileapex-part", 30)
        file("big.bin.new.fileapex-segpart", 2)
        file("big.bin.new.fileapex-segpart.fileapex-ranges", 2)
        file("holiday.jpg", 900)
        File(dir, "folder.fileapex-part").apply { mkdirs(); setLastModified(now - 90 * 3_600_000L) }
        AbandonedParts().sweep(dir.path, now)
        assertEquals(listOf("big.bin.new.fileapex-segpart", "big.bin.new.fileapex-segpart.fileapex-ranges", "folder.fileapex-part", "holiday.jpg"), left())
    }

    @Test
    fun aFolderIsReadOnceAnHourHoweverManyFilesArrive() {
        val parts = AbandonedParts()
        parts.sweep(dir.path, now)
        file("a.fileapex-part", 30)
        parts.sweep(dir.path, now + 60_000L)
        assertEquals(listOf("a.fileapex-part"), left())
        parts.sweep(dir.path, now + 3_600_001L)
        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun aFolderThatIsNotThereIsLeftAlone() = AbandonedParts().sweep(File(dir, "gone").path, now)
}
