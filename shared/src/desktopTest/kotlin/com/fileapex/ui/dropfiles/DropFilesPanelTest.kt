package com.fileapex.ui.dropfiles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.fileapex.testsupport.SceneFileDrag
import com.fileapex.ui.dnd.deviceFileDropTarget
import com.fileapex.ui.dnd.localFolderDropTarget
import com.fileapex.ui.motion.LocalReducedMotion
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A file drag reaches only the target under the pointer, also where the Drop Files panel lies over a folder list. */
class DropFilesPanelTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val hovered = linkedSetOf<String>()
    private val dropped = mutableListOf<String>()
    private val panel = DropFilesPanelState()

    private fun hover(name: String): (Boolean) -> Unit = { if (it) hovered += name else hovered -= name }

    /** Rail button at x 0..100, a device card and empty space above a folder list that fills the rest. */
    private fun scene() = ImageComposeScene(width = 800, height = 600, density = Density(1f)) {
        CompositionLocalProvider(LocalReducedMotion provides true) {
            DropFilesPanelLayout(
                panel = panel,
                shelf = {
                    Box(Modifier.fillMaxSize().deviceFileDropTarget(onHoverChange = hover("panel"), onFilesDropped = { dropped += "panel" }))
                }
            ) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(100.dp).fillMaxHeight()) {
                        Box(Modifier.size(100.dp).deviceFileDropTarget(onHoverChange = hover("rail"), onFilesDropped = { dropped += "rail" }))
                    }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().height(100.dp)) {
                            Box(Modifier.size(100.dp).deviceFileDropTarget(onHoverChange = hover("card"), onFilesDropped = { dropped += "card" }))
                        }
                        Box(Modifier.fillMaxSize().localFolderDropTarget(enabled = true, onFiles = { dropped += "folder" }, onHoverChanged = hover("folder")))
                    }
                }
            }
        }
    }

    private fun ImageComposeScene.settle() = repeat(5) { render(it * 200_000_000L) }

    private fun at(scene: ImageComposeScene, x: Float, y: Float): Pair<Set<String>, List<String>> {
        hovered.clear()
        dropped.clear()
        val drag = SceneFileDrag(scene, listOf(File(temp.root, "a.txt").apply { writeText("a") }))
        drag.start()
        drag.moveTo(Offset(x, y))
        val over = hovered.toSet()
        drag.dropAt(Offset(x, y))
        return over to dropped.toList()
    }

    @Test
    fun onlyTheTargetUnderThePointerLightsUpAndGetsTheFiles() {
        val scene = scene()
        scene.settle()
        assertEquals(setOf("rail") to listOf("rail"), at(scene, 50f, 50f))
        assertEquals(setOf("card") to listOf("card"), at(scene, 150f, 50f))
        assertEquals(setOf("folder") to listOf("folder"), at(scene, 500f, 400f))
        assertEquals("empty space", emptySet<String>() to emptyList<String>(), at(scene, 500f, 50f))
        assertEquals("under the rail button", emptySet<String>() to emptyList<String>(), at(scene, 50f, 400f))
        scene.close()
    }

    @Test
    fun theOpenPanelTakesTheDropOverTheFolderBehindIt() {
        val scene = scene()
        panel.anchor = Rect(0f, 200f, 100f, 280f)
        panel.toggle()
        scene.settle()
        val size = IntSize(DropFilesPanelSize.width.value.toInt(), DropFilesPanelSize.height.value.toInt())
        val origin = dropFilesPanelOrigin(panel.anchor!!, size, IntSize(800, 600), gap = 8)
        val spot = Offset(origin.x + size.width / 2f, origin.y + size.height / 2f)
        assertTrue("the panel lies over the folder list", spot.x > 100f && spot.y > 100f)
        assertEquals(setOf("panel") to listOf("panel"), at(scene, spot.x, spot.y))
        assertEquals("beside the panel", setOf("folder") to listOf("folder"), at(scene, 780f, 590f))

        panel.toggle()
        scene.settle()
        assertEquals("closed again", setOf("folder") to listOf("folder"), at(scene, spot.x, spot.y))
        scene.close()
    }

    @Test
    fun thePanelGrowsOutOfTheButtonOnItsSideAndStaysInTheWindow() {
        val size = IntSize(300, 300)
        val window = IntSize(1000, 700)
        assertEquals("right of a left rail", IntOffset(108, 150), dropFilesPanelOrigin(Rect(0f, 260f, 100f, 340f), size, window, gap = 8))
        assertEquals("left of a right rail", IntOffset(592, 150), dropFilesPanelOrigin(Rect(900f, 260f, 1000f, 340f), size, window, gap = 8))
        assertEquals("not above the window", 8, dropFilesPanelOrigin(Rect(0f, 0f, 100f, 80f), size, window, gap = 8).y)
        assertEquals("not below it", 392, dropFilesPanelOrigin(Rect(0f, 620f, 100f, 700f), size, window, gap = 8).y)
        assertEquals("a window narrower than the panel", 0, dropFilesPanelOrigin(Rect(0f, 0f, 100f, 80f), size, IntSize(280, 700), gap = 8).x)
    }

    @Test
    fun theButtonOpensAndClosesThePanel() {
        assertFalse(panel.isOpen)
        panel.toggle()
        assertTrue(panel.isOpen)
        panel.close()
        assertFalse(panel.isOpen)
    }
}
