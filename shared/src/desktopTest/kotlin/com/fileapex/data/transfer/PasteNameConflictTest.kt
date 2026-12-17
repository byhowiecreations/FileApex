package com.fileapex.data.transfer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.domain.model.ClipboardPayload
import com.fileapex.network.FileApexClient
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Pasting into a local folder follows the user's choice for each clashing name. */
class PasteNameConflictTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun clear() = TransferClipboard.clear()

    private fun copy(file: File) = TransferClipboard.copy(
        ClipboardPayload("self", "This device", "127.0.0.1", 0, file.path, file.name, file.length(), "text/plain", isLocalSource = true)
    )

    private fun paste(dir: File, choices: Map<String, NameConflictChoice>, trashed: MutableList<String>) = runBlocking {
        FileTransferService(client = FileApexClient(localDeviceId = { "self-test" }))
            .pasteIntoLocal(dir.path, choices) { paths -> paths.forEach { trashed += it; File(it).delete() } }
    }

    @Test fun replaceSkipAndKeepBoth() {
        val src = tmp.newFolder("src")
        val dest = tmp.newFolder("dest")
        val a = File(src, "a.txt").apply { writeText("new a") }
        val b = File(src, "b.txt").apply { writeText("new b") }
        val c = File(src, "c.txt").apply { writeText("new c") }
        listOf("a.txt", "b.txt", "c.txt").forEach { File(dest, it).writeText("old") }
        listOf(a, b, c).forEach(::copy)
        val trashed = mutableListOf<String>()

        val pasted = paste(
            dest,
            mapOf("a.txt" to NameConflictChoice.Replace, "b.txt" to NameConflictChoice.Skip, "c.txt" to NameConflictChoice.KeepBoth),
            trashed
        )

        assertEquals("new a", File(dest, "a.txt").readText())
        assertEquals(listOf(File(dest, "a.txt").path), trashed.map { File(it).path })
        assertEquals("old", File(dest, "b.txt").readText())
        assertEquals("old", File(dest, "c.txt").readText())
        assertEquals("new c", File(dest, "c (1).txt").readText())
        assertFalse(File(dest, "a (1).txt").exists())
        assertEquals(
            listOf(File(dest, "a.txt").path, File(dest, "c (1).txt").path),
            pasted.map { File(it).path }
        )
    }
}
