package com.fileapex.ui.explorer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.ui.theme.FileApexTheme
import java.awt.image.BufferedImage
import org.junit.Assert.assertEquals
import org.junit.Test

/** One key press, click or swipe moves the viewer by one file. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class FileViewerStepTest {
    private var at by mutableStateOf(1)
    private val seen = mutableListOf(1)
    private val picture = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB).toComposeImageBitmap()

    private fun go(to: Int) { at = to; seen += to }

    private fun viewer(act: ImageComposeScene.(frame: () -> Unit) -> Unit) {
        val scene = ImageComposeScene(width = 900, height = 700, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                FileViewer(
                    name = "$at.jpg", sizeText = "1 KB", position = at to 5, body = ViewerBody.Image(picture), canDownload = false, download = null,
                    canStartDownload = false, onDownload = {}, onClose = {},
                    onPrevious = if (at > 1) ({ go(at - 1) }) else null, onNext = if (at < 5) ({ go(at + 1) }) else null
                )
            }
        }
        var time = 0L
        val frame = { repeat(30) { time += 16_000_000L; scene.render(time) } }
        try { frame(); scene.act(frame) } finally { scene.close() }
    }

    private fun ImageComposeScene.press(key: Key, frame: () -> Unit) {
        sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown)); frame()
        sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp)); frame()
    }

    @Test
    fun anArrowKeyMovesByOne() {
        viewer { frame -> press(Key.DirectionRight, frame); press(Key.DirectionRight, frame); press(Key.DirectionLeft, frame) }
        assertEquals(listOf(1, 2, 3, 2), seen)
    }

    @Test
    fun holdingAnArrowKeyDownStillMovesByOne() {
        viewer { frame ->
            repeat(8) { sendKeyEvent(KeyEvent(Key.DirectionRight, KeyEventType.KeyDown)); frame() }
            sendKeyEvent(KeyEvent(Key.DirectionRight, KeyEventType.KeyUp)); frame()
            press(Key.DirectionRight, frame)
        }
        assertEquals(listOf(1, 2, 3), seen)
    }

    @Test
    fun theArrowsStayWhereTheyAreAndTheKeysGoOnWorkingAtTheLastFile() {
        viewer { frame ->
            val next = Offset(790f, 101f)
            repeat(6) {
                sendPointerEvent(PointerEventType.Move, next); frame()
                sendPointerEvent(PointerEventType.Press, next); frame()
                sendPointerEvent(PointerEventType.Release, next); frame()
            }
            press(Key.DirectionLeft, frame)
        }
        assertEquals(listOf(1, 2, 3, 4, 5, 4), seen)
    }
}
