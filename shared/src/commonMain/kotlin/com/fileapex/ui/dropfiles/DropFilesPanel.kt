package com.fileapex.ui.dropfiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp

/** Whether the Drop Files panel of the app window is open, and the button it grows out of, in window coordinates. */
class DropFilesPanelState {
    var isOpen by mutableStateOf(false)
        private set
    var anchor by mutableStateOf<Rect?>(null)

    fun toggle() {
        isOpen = !isOpen
    }

    /** Opened from somewhere other than the rail button, such as the More menu. */
    fun open(from: Rect?) {
        anchor = from
        isOpen = true
    }

    fun close() {
        isOpen = false
    }
}

val LocalDropFilesPanel = staticCompositionLocalOf<DropFilesPanelState?> { null }

/** Lays the Drop Files panel over [content] on a computer; phones show [content] alone. */
@Composable
expect fun DropFilesPanelHost(content: @Composable () -> Unit)

/** The Drop Files button of the side rail: opens the panel and takes dropped files. Nothing on a phone. */
@Composable
expect fun DropFilesRailItem(labelMaxWidth: Dp? = null)
