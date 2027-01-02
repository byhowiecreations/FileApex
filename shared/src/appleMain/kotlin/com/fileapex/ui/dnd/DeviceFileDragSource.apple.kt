package com.fileapex.ui.dnd

import androidx.compose.ui.Modifier
import com.fileapex.domain.model.RemoteFileItem

internal actual fun Modifier.dragSourceOf(
    item: RemoteFileItem,
    sourceDeviceId: String?,
    dragged: () -> List<RemoteFileItem>
): Modifier = this
