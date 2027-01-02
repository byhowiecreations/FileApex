package com.fileapex.ui.dnd

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.geometry.Offset
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import com.fileapex.util.cancellableCatching

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
actual fun Modifier.deviceFileDropTarget(
    enabled: Boolean,
    onHoverChange: (Boolean) -> Unit,
    onFilesDropped: (paths: List<String>) -> Unit,
    onDropPosition: (Offset) -> Unit,
    onDragInWindow: (Boolean) -> Unit
): Modifier {
    if (!enabled) return this

    val hoverHandler = rememberUpdatedState(onHoverChange)
    val dropHandler = rememberUpdatedState(onFilesDropped)
    val dropPositionHandler = rememberUpdatedState(onDropPosition)
    val windowHandler = rememberUpdatedState(onDragInWindow)

    val target = remember {
        object : DragAndDropTarget {
            override fun onStarted(event: DragAndDropEvent) {
                if (event.carriesFiles()) windowHandler.value(true)
            }

            override fun onEntered(event: DragAndDropEvent) {
                hoverHandler.value(true)
            }

            override fun onExited(event: DragAndDropEvent) {
                hoverHandler.value(false)
            }

            override fun onEnded(event: DragAndDropEvent) {
                hoverHandler.value(false)
                windowHandler.value(false)
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                hoverHandler.value(false)
                dropPositionHandler.value(event.dropOffsetInRoot())
                val paths = extractAbsoluteFilePaths(event)
                if (paths.isEmpty()) return false
                dropHandler.value(paths)
                return true
            }
        }
    }

    return this.dragAndDropTarget(
        shouldStartDragAndDrop = { event ->
            cancellableCatching("DeviceFileDropTarget onDrop") {
                event.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) ||
                event.awtTransferable.isDataFlavorSupported(DataFlavor.stringFlavor)
            }.getOrDefault(true)
        },
        target = target
    )
}

/** Files, or items of another device's pane; dragged text and links are neither. */
@OptIn(ExperimentalComposeUiApi::class)
private fun DragAndDropEvent.carriesFiles(): Boolean = cancellableCatching("DeviceFileDropTarget carriesFiles") {
    awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || linkedPayloads(awtTransferable).isNotEmpty()
}.getOrDefault(false)

/** What a drag out of a folder list carries: plain paths for this computer's items, links for another device's. */
internal fun linkedPayloads(dragged: Transferable): List<String> {
    if (!dragged.isDataFlavorSupported(DataFlavor.stringFlavor)) return emptyList()
    val text = cancellableCatching("DeviceFileDropTarget linkedPayloads") { dragged.getTransferData(DataFlavor.stringFlavor) as? String }.getOrNull()
    return dragPayloads(text.orEmpty())
}

@OptIn(ExperimentalComposeUiApi::class)
private fun DragAndDropEvent.dropOffsetInRoot(): Offset {
    val point = when (val native = nativeEvent) {
        is DropTargetDropEvent -> native.location
        is DropTargetDragEvent -> native.location
        else -> null
    } ?: return Offset.Unspecified
    return Offset(point.x.toFloat(), point.y.toFloat())
}

@OptIn(ExperimentalComposeUiApi::class)
@Suppress("UNCHECKED_CAST")
private fun extractAbsoluteFilePaths(event: DragAndDropEvent): List<String> {
    val transferable = cancellableCatching("DeviceFileDropTarget extractAbsoluteFilePaths") { event.awtTransferable }.getOrNull() ?: return emptyList()

    linkedPayloads(transferable).takeIf { it.isNotEmpty() }?.let { return it }

    if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        val files = cancellableCatching("DeviceFileDropTarget extractAbsoluteFilePaths 3") {
            transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
        }.getOrNull().orEmpty()
        val resolved = files.mapNotNull { entry ->
            val file = when (entry) {
                is File -> entry
                is String -> File(entry)
                else -> null
            } ?: return@mapNotNull null
            if (file.isFile || file.isDirectory) file.absolutePath else null
        }
        if (resolved.isNotEmpty()) return resolved
    }

    return (event.dragData() as? DragData.FilesList)?.readFilesOrEmpty().orEmpty()
}
