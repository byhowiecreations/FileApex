package com.fileapex.ui.dnd

import androidx.compose.ui.Modifier
import com.fileapex.domain.model.RemoteFileItem

/**
 * Desktop: Initiates an AWT drag (javaFileListFlavor for local, fileapex-transfer string for remote).
 * Android: no-op.
 */
expect fun Modifier.deviceFileDragSource(
    absolutePath: String?,
    sourceDeviceId: String? = null,
    fileName: String? = null,
    fileSize: Long = 0L,
    modifiedEpochMs: Long = 0L,
    enabled: Boolean = true
): Modifier

/** Lets a row or cell of [item] be dragged; [sourceDeviceId] is null for this device. */
internal fun Modifier.dragSourceOf(item: RemoteFileItem, sourceDeviceId: String?): Modifier = deviceFileDragSource(
    absolutePath = item.absolutePath,
    sourceDeviceId = sourceDeviceId,
    fileName = item.name,
    fileSize = if (item.isDirectory) 0L else item.sizeBytes,
    modifiedEpochMs = item.lastModified
)
