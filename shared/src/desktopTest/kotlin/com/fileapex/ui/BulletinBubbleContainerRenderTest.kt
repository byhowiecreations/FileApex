package com.fileapex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.BulletinBoardStyle
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.ui.theme.FileApexTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinBubbleContainerRenderTest {
    private fun render(
        style: BulletinBoardStyle,
        isMine: Boolean = true,
        highlighted: Boolean = false,
        isPinned: Boolean = false
    ): List<Int> {
        val scene = ImageComposeScene(width = 260, height = 120, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                Box(Modifier.background(Color(0xFF101418)).padding(30.dp)) {
                    BulletinBubbleContainer(
                        style = style,
                        isMine = isMine,
                        cardBg = Color(0xFF2A2F36),
                        isCustomGlass = false,
                        highlighted = highlighted,
                        isPinned = isPinned
                    ) { Box(Modifier.size(180.dp, 56.dp)) }
                }
            }
        }
        try {
            val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(scene.render(0L))
            return (0 until bitmap.height).flatMap { y -> (0 until bitmap.width).map { x -> bitmap.getColor(x, y) } }
        } finally {
            scene.close()
        }
    }

    @Test
    fun everyStyleLooksDifferentFromTheOthers() {
        val images = BulletinBoardStyle.entries.associateWith { render(it) }
        BulletinBoardStyle.entries.forEach { a ->
            BulletinBoardStyle.entries.filter { it.ordinal > a.ordinal }.forEach { b ->
                assertFalse("$a and $b render the same", images.getValue(a) == images.getValue(b))
            }
        }
    }

    @Test
    fun ownMessagesAreDrawnDifferentlyInEveryStyleExceptAeroGlass() {
        BulletinBoardStyle.entries.forEach { style ->
            val differs = render(style, isMine = true) != render(style, isMine = false)
            assertEquals("$style own vs other", style != BulletinBoardStyle.AERO_GLASS, differs)
        }
    }

    @Test
    fun highlightChangesOnlyTheStylesThatDrawAHighlightBorder() {
        BulletinBoardStyle.entries.forEach { style ->
            val differs = render(style, highlighted = true) != render(style, highlighted = false)
            val drawsHighlight = style == BulletinBoardStyle.DEFAULT || style == BulletinBoardStyle.MATERIAL_YOU
            assertEquals("$style highlight", drawsHighlight, differs)
        }
    }

    @Test
    fun onlyStickyNoteAndTornLedgerShowAPushPinWhenPinned() {
        BulletinBoardStyle.entries.forEach { style ->
            val differs = render(style, isPinned = true) != render(style, isPinned = false)
            val showsPin = style == BulletinBoardStyle.STICKY_NOTE || style == BulletinBoardStyle.TORN_LEDGER
            assertEquals("$style pin", showsPin, differs)
        }
    }

    @Test
    fun theBubbleActuallyDrawsSomething() {
        val background = 0xFF101418.toInt()
        BulletinBoardStyle.entries.forEach { style ->
            assertTrue("$style drew nothing", render(style).any { it != background })
        }
    }
}
