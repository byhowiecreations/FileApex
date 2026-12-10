package com.fileapex.ui.explorer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The anchor remembers where an item was last pressed, inside the item, so its context menu opens there. */
class ContextMenuAnchorTest {
    private fun anchor(width: Int = 400, height: Int = 60) = ContextMenuAnchor().also { it.onSize(IntSize(width, height)) }

    @Test
    fun thePressPointIsKept() {
        val anchor = anchor().also { it.onPress(Offset(120f, 30f)) }
        assertEquals(IntOffset(120, 30), anchor.pressPx())
    }

    @Test
    fun withoutAPressThereIsNoPoint() {
        assertNull(anchor().pressPx())
    }

    @Test
    fun aPressOutsideTheItemIsPulledBackInside() {
        val anchor = anchor().also { it.onPress(Offset(-20f, 500f)) }
        assertEquals(IntOffset(0, 60), anchor.pressPx())
    }

    @Test
    fun theLatestPressWins() {
        val anchor = anchor()
        anchor.onPress(Offset(10f, 10f))
        anchor.onPress(Offset(390f, 50f))
        assertEquals(IntOffset(390, 50), anchor.pressPx())
    }
}
