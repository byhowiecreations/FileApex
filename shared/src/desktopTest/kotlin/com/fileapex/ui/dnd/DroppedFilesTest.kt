package com.fileapex.ui.dnd

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragData
import java.awt.dnd.InvalidDnDOperationException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class DroppedFilesTest {
    private fun filesList(read: () -> List<String>) = object : DragData.FilesList {
        override fun readFiles(): List<String> = read()
    }

    @Test
    fun aReadableDropGivesItsFiles() {
        assertEquals(listOf("file:///tmp/a.txt"), filesList { listOf("file:///tmp/a.txt") }.readFilesOrEmpty())
    }

    @Test
    fun aDropThatCarriesTextInsteadOfFileUrisIsRefusedNotThrown() {
        val dropOfATitle = filesList {
            throw InvalidDnDOperationException("java.net.URISyntaxException: Illegal character in path at index 6: Freeze on drag and drop file transfer")
        }
        assertEquals(emptyList<String>(), dropOfATitle.readFilesOrEmpty())
    }

    @Test
    fun cancellationStillPropagates() {
        assertThrows(CancellationException::class.java) {
            filesList { throw CancellationException("stop") }.readFilesOrEmpty()
        }
    }
}
