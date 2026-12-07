package com.fileapex.ui.notes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** On desktop a post's text is selectable; the post menu and the swipe still have to work with the pointer over that text. */
class NoteDesktopGesturesTest {
    private val overText = Offset(60f, 40f)

    private class Probe {
        var menus = 0
        var offsetPx = 0f
        var revealed: Boolean? = null
    }

    private fun scene(probe: Probe, content: @androidx.compose.runtime.Composable (Probe) -> Unit): ImageComposeScene =
        ImageComposeScene(width = 400, height = 200, density = Density(1f)) { content(probe) }.also { it.render() }

    private fun ImageComposeScene.send(type: PointerEventType, at: Offset, secondary: Boolean = false, time: Long = 0L) {
        sendPointerEvent(
            type,
            at,
            timeMillis = time,
            type = PointerType.Mouse,
            buttons = PointerButtons(isPrimaryPressed = !secondary && type != PointerEventType.Release, isSecondaryPressed = secondary && type != PointerEventType.Release)
        )
        render()
    }

    private fun postWithSelectableText(probe: Probe, swipe: Boolean): @androidx.compose.runtime.Composable (Probe) -> Unit = {
        val state = rememberNoteSwipeReveal(revealed = false, actionWidthPx = 156f)
        probe.offsetPx = state.offsetPx
        Box(
            Modifier.fillMaxSize()
                .onRightClick(enabled = true) { probe.menus++ }
                .then(if (swipe) Modifier.noteSwipeDragOverText(state) { probe.revealed = it } else Modifier)
        ) {
            SelectionContainer { Text("https://example.com/a-link-with-some-text") }
        }
    }

    @Test
    fun aRightClickOverSelectableTextOpensThePostMenu() {
        val probe = Probe()
        val scene = scene(probe, postWithSelectableText(probe, swipe = false))
        scene.send(PointerEventType.Press, overText, secondary = true)
        scene.send(PointerEventType.Release, overText, secondary = true, time = 40)
        scene.close()
        assertEquals(1, probe.menus)
    }

    @Test
    fun aRightClickOverAlreadySelectedTextStillOpensThePostMenu() {
        val probe = Probe()
        val scene = scene(probe, postWithSelectableText(probe, swipe = false))
        scene.send(PointerEventType.Press, Offset(20f, 40f), time = 0)
        for (step in 1..10) scene.send(PointerEventType.Move, Offset(20f + step * 12f, 40f), time = step * 16L)
        scene.send(PointerEventType.Release, Offset(140f, 40f), time = 200)
        scene.send(PointerEventType.Press, overText, secondary = true, time = 600)
        scene.send(PointerEventType.Release, overText, secondary = true, time = 640)
        scene.close()
        assertEquals(1, probe.menus)
    }

    @Test
    fun aLeftClickOverSelectableTextDoesNotOpenThePostMenu() {
        val probe = Probe()
        val scene = scene(probe, postWithSelectableText(probe, swipe = false))
        scene.send(PointerEventType.Press, overText)
        scene.send(PointerEventType.Release, overText, time = 40)
        scene.close()
        assertEquals(0, probe.menus)
    }

    @Test
    fun aHorizontalDragStartingOverSelectableTextSwipesThePost() {
        val probe = Probe()
        val scene = scene(probe, postWithSelectableText(probe, swipe = true))
        scene.send(PointerEventType.Press, overText)
        var x = overText.x
        for (step in 1..8) {
            x -= 12f
            scene.send(PointerEventType.Move, Offset(x, overText.y), time = step * 16L)
        }
        scene.send(PointerEventType.Release, Offset(x, overText.y), time = 200)
        scene.render()
        scene.close()
        assertTrue("the post should have been dragged left", probe.revealed != null)
    }

    @Test
    fun aVerticalDragOverTextIsLeftToTextSelectionAndScrolling() {
        val probe = Probe()
        val scene = scene(probe, postWithSelectableText(probe, swipe = true))
        scene.send(PointerEventType.Press, overText)
        var y = overText.y
        for (step in 1..8) {
            y += 12f
            scene.send(PointerEventType.Move, Offset(overText.x, y), time = step * 16L)
        }
        scene.send(PointerEventType.Release, Offset(overText.x, y), time = 200)
        scene.close()
        assertEquals(null, probe.revealed)
    }
}
