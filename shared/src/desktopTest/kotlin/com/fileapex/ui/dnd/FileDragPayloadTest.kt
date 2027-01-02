package com.fileapex.ui.dnd

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.TransferDropUri
import com.fileapex.testsupport.SceneFileDrag
import java.awt.datatransfer.DataFlavor
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What a drag out of a folder list carries, and what the places it is dropped on are handed. */
class FileDragPayloadTest {
    @get:Rule
    val temp = TemporaryFolder()

    @After
    fun tidy() {
        ActiveDrag.sourcePaths = emptySet()
    }

    private fun item(path: String, folder: Boolean = false) =
        RemoteFileItem(name = path.substringAfterLast('/'), absolutePath = path, sizeBytes = 3L, lastModified = 5L, isDirectory = folder, mimeType = "")

    private fun localItem(name: String) = item(temp.newFile(name).path)

    @Test
    fun draggingASelectedItemTakesTheWholeSelectionInListOrder() {
        val (a, b, c) = listOf(item("/a"), item("/b"), item("/c"))
        val shown = listOf(a, b, c)
        assertEquals(listOf(a, c), draggedItems(c, setOf(c.id, a.id), shown))
        assertEquals("an item outside the selection goes alone", listOf(b), draggedItems(b, setOf(a.id, c.id), shown))
        assertEquals(listOf(b), draggedItems(b, emptySet(), shown))
    }

    @Test
    fun theLinksOfADragAreReadBackAsPathsHereAndLinksElsewhere() {
        val items = listOf(item("/sdcard/line\nbreak.txt"), item("/sdcard/Album", folder = true))
        assertEquals(items.map { it.absolutePath }, dragPayloads(dragLinksOf(items, null)))
        val remote = dragPayloads(dragLinksOf(items, "fx-phone")).map { checkNotNull(TransferDropUri.parse(it)) }
        assertEquals(items.map { it.absolutePath }, remote.map { it.path })
        assertEquals(listOf(false, true), remote.map { it.isDirectory })
        assertEquals(emptyList<String>(), dragPayloads("hello"))
        assertEquals(emptyList<String>(), dragPayloads(""))
    }

    @Test
    fun otherAppsGetEveryDraggedFileThatStillExists() {
        val one = localItem("one.txt")
        val two = localItem("two.txt")
        val dragged = checkNotNull(fileDragTransferable(listOf(one, two, item("/gone.txt")), sourceDeviceId = null))
        assertEquals(listOf(File(one.absolutePath), File(two.absolutePath)), dragged.getTransferData(DataFlavor.javaFileListFlavor))
        assertNull(fileDragTransferable(listOf(item("/gone.txt")), sourceDeviceId = null))
    }

    private fun dropOn(modifier: @androidx.compose.runtime.Composable (MutableList<String>) -> Modifier, items: List<RemoteFileItem>, from: String?): List<String> {
        val received = mutableListOf<String>()
        val scene = ImageComposeScene(100, 100, Density(1f)) { Box(Modifier.fillMaxSize().then(modifier(received))) }
        try {
            scene.render(0)
            val drag = SceneFileDrag(scene, checkNotNull(fileDragTransferable(items, from)))
            drag.start()
            drag.moveTo(Offset(50f, 50f))
            assertTrue(drag.dropAt(Offset(50f, 50f)))
        } finally {
            scene.close()
        }
        return received
    }

    private fun tile(items: List<RemoteFileItem>, from: String?) =
        dropOn({ got -> Modifier.deviceFileDropTarget(onHoverChange = {}, onFilesDropped = { got += it }) }, items, from)

    private fun folder(items: List<RemoteFileItem>, from: String?) =
        dropOn({ got -> Modifier.localFolderDropTarget(enabled = true, onFiles = { got += it }, onHoverChanged = {}, onDragMove = {}, onDragEnded = {}) }, items, from)

    @Test
    fun filesOfThisComputerArriveAsPlainPathsEverywhere() {
        val items = listOf(localItem("50% of it, é.txt"), localItem("two.txt"))
        val paths = items.map { it.absolutePath }
        assertEquals("device tiles, friend cards, notes, Drop Files", paths, tile(items, null))
        assertEquals(paths, folder(items, null))
    }

    @Test
    fun everyItemOfAnotherDeviceArrivesWithItsDeviceAndKind() {
        val items = listOf(item("/sdcard/a.jpg"), item("/sdcard/Album", folder = true))
        for (received in listOf(tile(items, "fx-phone"), folder(items, "fx-phone"))) {
            val parsed = received.map { checkNotNull(TransferDropUri.parse(it)) }
            assertEquals(listOf("/sdcard/a.jpg", "/sdcard/Album"), parsed.map { it.path })
            assertEquals(listOf(false, true), parsed.map { it.isDirectory })
            assertTrue(parsed.all { it.sourceDeviceId == "fx-phone" })
        }
    }

    @Test
    fun aDropOnAnyDraggedFolderGoesToTheFolderTheyAreIn() {
        val highlight = ExplorerDropHighlight()
        highlight.updateSpot("b", "/home/B", Rect(0f, 0f, 10f, 10f))
        highlight.updateSpot("c", "/home/C", Rect(20f, 0f, 30f, 10f))
        ActiveDrag.sourcePaths = setOf("/home/A", "/home/B")
        highlight.hoverAt(Offset(5f, 5f), "/home")
        assertEquals("/home", highlight.path)
        highlight.hoverAt(Offset(25f, 5f), "/home")
        assertEquals("/home/C", highlight.path)
    }
}
