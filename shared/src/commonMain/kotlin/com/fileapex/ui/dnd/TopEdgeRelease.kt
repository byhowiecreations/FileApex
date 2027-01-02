package com.fileapex.ui.dnd

import androidx.compose.ui.geometry.Offset

/**
 * Notices a drag let go above the window. Android's status bar takes the drop there, so the app only hears that the drag
 * left the window over the top zone and then that it ended without anyone accepting it.
 */
internal class TopEdgeRelease {
    private var last: Offset? = null
    private var leftAt: Offset? = null

    fun entered() {
        last = null
        leftAt = null
    }

    fun moved(position: Offset) {
        last = position
    }

    /** [leftWindow] is false when the drag only moved on to another place in the window. */
    fun exited(leftWindow: Boolean) {
        leftAt = if (leftWindow) last else null
        last = null
    }

    /** Where the drag left the window when it was let go above it, else null. */
    fun ended(accepted: Boolean): Offset? {
        val released = leftAt.takeUnless { accepted }
        last = null
        leftAt = null
        return released
    }
}
