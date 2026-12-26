package com.fileapex.data.files

import com.fileapex.platform.renameLocalEntry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A run changes every name or none, whatever the names have to do with each other, and what it returns takes it back. */
class BulkRenameTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun make(vararg names: String) = names.forEach { File(tmp.root, it).apply { parentFile.mkdirs(); writeText(it) } }
    private fun step(name: String, to: String) = RenameStep(File(tmp.root, name).path, to)
    private fun tree() = tmp.root.walkTopDown().filter { it.isFile }.associate { it.relativeTo(tmp.root).path.replace('\\', '/') to it.readText() }
    private fun run(steps: List<RenameStep>) = runBlocking { BulkRename.run(steps) { path, name -> renameLocalEntry(path, name) } }
    private fun undo(steps: List<RenameStep>) = runBlocking { BulkRename.undo(steps) { path, name -> renameLocalEntry(path, name) } }

    private fun roundTrip(steps: List<RenameStep>, after: Map<String, String>) {
        val before = tree()
        val back = run(steps)
        assertEquals(after, tree())
        undo(back)
        assertEquals(before, tree())
    }

    @Test fun namesCanTradePlacesAndMoveUpAChain() {
        make("a", "b", "1", "2", "3")
        roundTrip(
            listOf(step("a", "b"), step("b", "a"), step("1", "2"), step("2", "3"), step("3", "4")),
            mapOf("a" to "b", "b" to "a", "2" to "1", "3" to "2", "4" to "3")
        )
    }

    @Test fun onlyTheCaseCanChange() {
        make("photo.JPG")
        val back = run(listOf(step("photo.JPG", "photo.jpg")))
        assertEquals(listOf("photo.jpg"), tmp.root.list()!!.toList())
        undo(back)
        assertEquals(listOf("photo.JPG"), tmp.root.list()!!.toList())
    }

    @Test fun aFolderAndAFileInsideItCanBothBeRenamed() {
        make("d/x.txt")
        roundTrip(listOf(step("d", "e"), step("d/x.txt", "y.txt")), mapOf("e/y.txt" to "d/x.txt"))
    }

    @Test fun aFailureInTheMiddlePutsEveryNameBack() {
        make("a", "b", "c", "taken")
        val before = tree()
        val failure = runCatching { run(listOf(step("a", "b"), step("b", "a"), step("c", "taken"))) }
        assertTrue(failure.isFailure)
        assertEquals(before, tree())
    }

    @Test fun anUnchangedNameIsLeftAlone() {
        make("a")
        assertEquals(emptyList<RenameStep>(), run(listOf(step("a", "a"))))
    }
}
