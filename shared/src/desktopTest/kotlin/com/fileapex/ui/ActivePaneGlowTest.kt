package com.fileapex.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import org.junit.Assert.assertEquals
import org.junit.Test

/** The first press on the other pane makes it active; what was pressed must still react to that same press. */
class ActivePaneGlowTest {
    private var active by mutableStateOf(false)
    private var held = 0
    private var clicked = 0
    private var bounds = Rect.Zero

    private fun scene(desktop: Boolean) = ImageComposeScene(width = 300, height = 300) {
        // Read here, so the row gets new callbacks when the pane becomes active, as in the split view.
        val nowActive = active
        Box(
            Modifier.fillMaxSize().activePaneGlow(nowActive, Color.Green).pointerInput(Unit) {
                awaitPointerEventScope { while (true) if (awaitPointerEvent().type == PointerEventType.Press) active = true }
            }
        ) {
            val row = explorerItemRowModifier(
                desktopSelection = desktop,
                isSelectionMode = false,
                onClick = { if (nowActive) clicked++ },
                onLongClick = { if (nowActive) held++ },
                onToggleSelect = {},
                onExtendSelect = {},
                onActivate = {},
                onSecondaryClick = {}
            )
            Box(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInRoot() }.then(row)) {}
        }
    }

    private fun ImageComposeScene.press(type: PointerType, holdMs: Long) {
        val start = System.nanoTime()
        val button = PointerButton.Primary.takeIf { type == PointerType.Mouse }
        val at = Offset(100f, 100f)
        render(0)
        sendPointerEvent(PointerEventType.Press, at, type = type, buttons = button?.let { PointerButtons(isPrimaryPressed = true) }, button = button)
        do {
            render(System.nanoTime() - start)
            Thread.sleep(16)
        } while (System.nanoTime() - start < holdMs * 1_000_000)
        sendPointerEvent(PointerEventType.Release, at, type = type, button = button)
        render(System.nanoTime() - start)
    }

    private fun with(desktop: Boolean, block: ImageComposeScene.() -> Unit) {
        val scene = scene(desktop)
        try { scene.block() } finally { scene.close() }
    }

    @Test fun nothingMovesWhenAPaneBecomesActive() = with(desktop = false) {
        render(0)
        val before = bounds
        active = true
        repeat(3) { render(16_000_000L * (it + 1)) }
        assertEquals(before, bounds)
    }

    @Test fun aHoldThatMakesThePaneActiveStillOpensTheMenu() = with(desktop = false) {
        press(PointerType.Touch, holdMs = 1_000)
        assertEquals(1, held)
        assertEquals(0, clicked)
    }

    @Test fun aClickThatMakesThePaneActiveStillCounts() = with(desktop = true) {
        press(PointerType.Mouse, holdMs = 80)
        assertEquals(1, clicked)
    }
}
