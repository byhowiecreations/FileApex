package com.fileapex.ui.explorer

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** A context menu opens at the pointer; where it would run off the window it opens to the other side of the pointer instead. */
class ContextMenuPlacementTest {
    private val window = IntSize(1000, 800)
    private val menu = IntSize(300, 200)
    private val row = IntRect(40, 300, 960, 360)

    @Test
    fun theMenuOpensAtThePointerWhenItFits() {
        assertEquals(IntOffset(240, 330), ContextMenuPlacement.place(row, IntOffset(200, 30), menu, window))
    }

    @Test
    fun aPointerNearTheRightEdgeOpensTheMenuToItsLeft() {
        assertEquals(IntOffset(940 - 300, 330), ContextMenuPlacement.place(row, IntOffset(900, 30), menu, window))
    }

    @Test
    fun aPointerNearTheBottomOpensTheMenuAboveIt() {
        val low = IntRect(40, 700, 960, 760)
        assertEquals(IntOffset(240, 730 - 200), ContextMenuPlacement.place(low, IntOffset(200, 30), menu, window))
    }

    @Test
    fun theMenuNeverLeavesTheWindow() {
        val tiny = IntSize(250, 150)
        assertEquals(IntOffset(0, 0), ContextMenuPlacement.place(IntRect(0, 0, 250, 150), IntOffset(120, 70), menu, tiny))
    }

    @Test
    fun withoutAPressTheMenuOpensUnderTheItem() {
        assertEquals(IntOffset(40, 360), ContextMenuPlacement.place(row, null, menu, window))
    }
}
