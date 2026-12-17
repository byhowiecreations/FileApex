package com.fileapex.ui.dnd

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset

/**
 * Android: accepts a file drag carrying a FileApex transfer link, reports when one starts, hovers and ends, and hands
 * the dropped link to [onDrop] with the drop position in this element. Desktop: no-op.
 */
expect fun Modifier.flickTopZoneTarget(
    onActiveChange: (Boolean) -> Unit,
    onHoverChange: (Boolean) -> Unit,
    onDrop: (link: String, position: Offset) -> Boolean
): Modifier
