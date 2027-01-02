package com.fileapex.ui.dropfiles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.testsupport.SceneFileDrag
import com.fileapex.ui.adaptive.RailItem
import com.fileapex.ui.adaptive.SimpleRailEntry
import com.fileapex.ui.adaptive.bottomRailEntry
import com.fileapex.ui.adaptive.hiddenRailEntries
import com.fileapex.ui.adaptive.simple.SimpleBottomBarLayoutPolicy
import com.fileapex.ui.adaptive.simple.SimpleRailCatalog
import com.fileapex.ui.dnd.deviceFileDropTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DropFilesRailTest {
    @Test
    fun dropFilesIsLastOnTheDesktopRailAndNowhereOnAPhone() {
        assertEquals(
            listOf(SimpleRailEntry.Home, SimpleRailEntry.LocalFiles, SimpleRailEntry.Browse, SimpleRailEntry.Settings, SimpleRailEntry.DropFiles),
            SimpleRailCatalog.railEntries(isDesktop = true)
        )
        assertEquals(SimpleRailCatalog.primaryEntries(), SimpleRailCatalog.railEntries(isDesktop = false))
        assertFalse(SimpleRailEntry.DropFiles in SimpleBottomBarLayoutPolicy.tabs())
        assertEquals("drop_files", SimpleRailCatalog.labelKey(SimpleRailEntry.DropFiles))
    }

    @Test
    fun aShortWindowMovesDropFilesToMoreAfterSettings() {
        val heights = SimpleRailCatalog.railEntries(isDesktop = true).associateWith { 100 }
        assertTrue(hiddenRailEntries(heights, moreHeight = 90, available = 500).isEmpty())
        assertEquals(setOf(SimpleRailEntry.DropFiles), hiddenRailEntries(heights, moreHeight = 90, available = 490))
    }

    private fun texts(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap(::texts)

    @OptIn(ExperimentalComposeUiApi::class)
    private fun ImageComposeScene.allTexts(): List<String> = semanticsOwners.flatMap { texts(it.unmergedRootSemanticsNode) }

    @Test
    fun dropFilesHasTheBottomOfTheRailAndSettingsKeepsItWithoutDropFiles() {
        assertEquals(SimpleRailEntry.DropFiles, bottomRailEntry(SimpleRailCatalog.railEntries(isDesktop = true)))
        assertEquals(SimpleRailEntry.Settings, bottomRailEntry(SimpleRailCatalog.railEntries(isDesktop = false)))
        assertEquals("pushed into More", null, bottomRailEntry(listOf(SimpleRailEntry.Home, SimpleRailEntry.LocalFiles)))
    }

    @Test
    fun theTileShowsWhatADropWouldDoBeforeWhatItHolds() {
        assertEquals(DropTileLook.Empty, dropTileLook(count = 0, dragInWindow = false, dragOver = false))
        assertEquals(DropTileLook.Holding, dropTileLook(count = 2, dragInWindow = false, dragOver = false))
        assertEquals(DropTileLook.Inviting, dropTileLook(count = 2, dragInWindow = true, dragOver = false))
        assertEquals(DropTileLook.Receiving, dropTileLook(count = 0, dragInWindow = true, dragOver = true))
    }

    @Test
    fun theTileInvitesWhileADragIsAnywhereInTheWindowAndReceivesOnlyUnderThePointer() {
        var inWindow = false
        var over = false
        val scene = ImageComposeScene(width = 300, height = 300, density = Density(1f)) {
            Box(Modifier.size(100.dp).deviceFileDropTarget(onHoverChange = { over = it }, onFilesDropped = {}, onDragInWindow = { inWindow = it }))
        }
        scene.render(0)
        val drag = SceneFileDrag(scene, emptyList())
        drag.start()
        drag.moveTo(Offset(250f, 250f))
        assertTrue(inWindow)
        assertFalse(over)
        drag.moveTo(Offset(50f, 50f))
        assertTrue(over)
        drag.leave()
        assertFalse("the drag left the window", inWindow || over)

        drag.start()
        drag.dropAt(Offset(250f, 250f))
        assertFalse("the drag ended elsewhere", inWindow || over)
        scene.close()
    }

    @Test
    fun theTileShowsItsCount() {
        val scene = ImageComposeScene(width = 300, height = 300, density = Density(1f)) {
            DropFilesTile(label = "Drop Files", tooltip = "", count = 3, look = DropTileLook.Holding, isOpen = false, onClick = {})
        }
        scene.render(0)
        assertTrue(scene.allTexts().containsAll(listOf("3", "Drop Files")))
        scene.close()
    }

    @Test
    fun aRailItemNamesItselfUnderThePointer() {
        val scene = ImageComposeScene(width = 300, height = 300, density = Density(1f)) {
            Box { RailItem(selected = false, onClick = {}, icon = Icons.Outlined.Home, label = "Home") }
        }
        scene.render(0)
        fun shown() = scene.allTexts().count { it == "Home" }
        assertEquals(1, shown())
        scene.sendPointerEvent(PointerEventType.Enter, Offset(30f, 20f))
        scene.sendPointerEvent(PointerEventType.Move, Offset(31f, 20f))
        val deadline = System.nanoTime() + 5_000_000_000L
        var frame = 1L
        while (shown() < 2 && System.nanoTime() < deadline) {
            Thread.onSpinWait()
            scene.render(frame++ * 16_000_000L)
        }
        assertEquals("the label and its tooltip", 2, shown())
        scene.close()
    }
}
