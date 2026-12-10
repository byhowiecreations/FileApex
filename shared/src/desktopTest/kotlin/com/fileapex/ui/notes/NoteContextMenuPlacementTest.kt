package com.fileapex.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.ui.explorer.ContextMenuAnchor
import com.fileapex.ui.explorer.PointerMenu
import com.fileapex.ui.explorer.trackContextMenuAnchor
import org.junit.Assert.assertTrue
import org.junit.Test

/** A right-aligned post's menu opens beside the pointer, not at the row's left edge or the bottom of the window. */
class NoteContextMenuPlacementTest {
    private var clock = 0L

    private fun ImageComposeScene.send(type: PointerEventType, at: Offset, secondary: Boolean) {
        clock += 20
        sendPointerEvent(
            type, at, timeMillis = clock, type = PointerType.Mouse,
            buttons = PointerButtons(isPrimaryPressed = !secondary && type != PointerEventType.Release, isSecondaryPressed = secondary && type != PointerEventType.Release)
        )
        render()
    }

    /** Left, top, right and bottom of the menu surface (the theme's surface container colour). */
    private fun ImageComposeScene.paintedBounds(): IntArray {
        val image = render()
        val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image)
        var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE; var maxX = -1; var maxY = -1
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val px = bitmap.getColor(x, y)
            if (px == 0xFFF3EDF7.toInt()) {
                minX = minOf(minX, x); minY = minOf(minY, y); maxX = maxOf(maxX, x); maxY = maxOf(maxY, y)
            }
        }
        return intArrayOf(minX, minY, maxX, maxY)
    }

    @Test
    fun theMenuOpensNextToThePointerOverARightAlignedPost() {
        val scene = ImageComposeScene(width = 800, height = 600, density = Density(1f)) {
            MaterialTheme {
                var open by remember { mutableStateOf(false) }
                val anchor = remember { ContextMenuAnchor() }
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    Box(Modifier.fillMaxWidth().height(60.dp).align(Alignment.Center).trackContextMenuAnchor(anchor)) {
                        PointerMenu(expanded = open, anchor = anchor, onDismissRequest = { open = false }) {
                            Text("Copy to clipboard")
                            Text("Lock attachment")
                        }
                        Box(Modifier.align(Alignment.CenterEnd).width(200.dp).height(60.dp).background(Color(0xFFCCCCCC))
                            .onRightClick(enabled = true) { open = true }) { Text("a post", color = Color.Black) }
                    }
                }
            }
        }
        scene.render()
        val at = Offset(700f, 300f)
        scene.send(PointerEventType.Press, at, secondary = true)
        scene.send(PointerEventType.Release, at, secondary = false)
        val (left, top, right, bottom) = scene.paintedBounds().toList()
        scene.close()
        assertTrue("a menu was painted", right > 0)
        assertTrue("menu ($left,$top,$right,$bottom) is within reach of the pointer horizontally", right >= 600 && left > 300)
        assertTrue("menu ($left,$top,$right,$bottom) is not at the bottom of the window", bottom < 580)
    }
}
