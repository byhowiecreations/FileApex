package com.fileapex.ui.dnd

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset

actual fun Modifier.flickTopZoneTarget(
    onActiveChange: (Boolean) -> Unit,
    onHoverChange: (Boolean) -> Unit,
    onDrop: (link: String, position: Offset) -> Boolean
): Modifier = this
