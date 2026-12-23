package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

object ContextMenuPlacement {
    /**
     * The menu opens with its top-left corner at the pointer. Where that would run past the right or bottom edge of
     * the window it opens to the left of, or above, the pointer when that side has room, otherwise it stays against
     * the window edge nearest the pointer. It is never moved outside the window.
     */
    fun place(anchor: IntRect, press: IntOffset?, menu: IntSize, window: IntSize): IntOffset {
        if (press == null) return IntOffset(anchor.left, anchor.bottom).fitted(menu, window)
        var x = anchor.left + press.x
        var y = anchor.top + press.y
        if (x + menu.width > window.width && x - menu.width >= 0) x -= menu.width
        if (y + menu.height > window.height && y - menu.height >= 0) y -= menu.height
        return IntOffset(x, y).fitted(menu, window)
    }

    private fun IntOffset.fitted(menu: IntSize, window: IntSize) = IntOffset(
        x.coerceIn(0, maxOf(0, window.width - menu.width)),
        y.coerceIn(0, maxOf(0, window.height - menu.height))
    )
}

/** A menu that opens at the pointer press recorded by [anchor] (under the item when there is none), kept inside the window. */
@Composable
fun PointerMenu(
    expanded: Boolean,
    anchor: ContextMenuAnchor?,
    onDismissRequest: () -> Unit,
    shape: Shape = RoundedCornerShape(12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    if (!expanded) return
    val position = remember(anchor) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                ContextMenuPlacement.place(anchorBounds, anchor?.pressPx(), popupContentSize, windowSize)
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = true)) {
        Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Column(Modifier.width(IntrinsicSize.Max).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = content)
        }
    }
}
