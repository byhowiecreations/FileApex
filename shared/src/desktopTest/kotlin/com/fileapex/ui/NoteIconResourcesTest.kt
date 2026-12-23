package com.fileapex.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The iPhone has no platform drawables, so its bulletin board icons come from the shared Compose resources. */
class NoteIconResourcesTest {
    @Test
    fun everyNoteIconKindHasAnImageInTheSharedResources() {
        val missing = NoteIconKind.entries
            .map { File("src/commonMain/composeResources/drawable/note_${it.name.lowercase()}.png") }
            .filterNot { it.isFile && it.length() > 0 }
            .map { it.name }
        assertTrue("Missing shared note icons: $missing", missing.isEmpty())
    }
}
