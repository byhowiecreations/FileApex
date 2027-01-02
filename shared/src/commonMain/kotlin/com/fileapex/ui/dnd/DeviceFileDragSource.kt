package com.fileapex.ui.dnd

import androidx.compose.ui.Modifier
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.TransferDropUri

/**
 * Lets a row or cell of [item] be dragged; [sourceDeviceId] is null for this device. The drag carries everything
 * [dragged] names when it starts: as links inside the app, and on a computer as files for other apps too. An iPhone has no
 * such drag.
 */
internal expect fun Modifier.dragSourceOf(
    item: RemoteFileItem,
    sourceDeviceId: String?,
    dragged: () -> List<RemoteFileItem>
): Modifier

/** What a drag that starts on [item] takes along: the whole selection when [item] is part of it, else just [item]. */
internal fun draggedItems(item: RemoteFileItem, selectedIds: Set<String>, shown: List<RemoteFileItem>): List<RemoteFileItem> =
    if (item.id in selectedIds) shown.filter { it.id in selectedIds } else listOf(item)

/** The text a drag of [items] carries, one link per line; a link never holds a line break itself. */
internal fun dragLinksOf(items: List<RemoteFileItem>, sourceDeviceId: String?): String =
    items.joinToString("\n") { dragLinkOf(it, sourceDeviceId) }

/** What [text] of a drag stands for: plain paths for this device's items, links for another device's, nothing for other text. */
internal fun dragPayloads(text: String): List<String> {
    if (!TransferDropUri.isTransferUri(text)) return emptyList()
    return text.lines().mapNotNull { link -> TransferDropUri.parse(link)?.let { if (it.isLocal) it.path else link } }
}

private fun dragLinkOf(item: RemoteFileItem, sourceDeviceId: String?): String = TransferDropUri.build(
    sourceDeviceId = sourceDeviceId,
    absolutePath = item.absolutePath,
    name = item.name.ifBlank { item.absolutePath.substringAfterLast('/') },
    size = if (item.isDirectory) 0L else item.sizeBytes,
    modifiedEpochMs = item.lastModified,
    isDirectory = item.isDirectory
)
