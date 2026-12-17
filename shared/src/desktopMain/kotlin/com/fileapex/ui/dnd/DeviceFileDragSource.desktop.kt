package com.fileapex.ui.dnd

import com.fileapex.presentation.TransferDropUri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.draganddrop.DragAndDropTransferable
import androidx.compose.ui.graphics.drawscope.DrawScope
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File

private class FileApexTransferable(
    private val localFiles: List<File>,
    private val payloadUri: String?
) : Transferable {
    private val flavors: Array<DataFlavor> = listOfNotNull(
        DataFlavor.javaFileListFlavor.takeIf { localFiles.isNotEmpty() },
        DataFlavor.stringFlavor.takeIf { payloadUri != null }
    ).toTypedArray()

    override fun getTransferDataFlavors(): Array<DataFlavor> = flavors

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean =
        flavor in flavors

    override fun getTransferData(flavor: DataFlavor): Any {
        if (flavor == DataFlavor.javaFileListFlavor && localFiles.isNotEmpty()) {
            return localFiles
        }
        if (flavor == DataFlavor.stringFlavor && payloadUri != null) {
            return payloadUri
        }
        throw UnsupportedFlavorException(flavor)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
actual fun Modifier.deviceFileDragSource(
    absolutePath: String?,
    sourceDeviceId: String?,
    fileName: String?,
    fileSize: Long,
    enabled: Boolean
): Modifier {
    if (!enabled || absolutePath.isNullOrBlank()) return this

    val isLocal = sourceDeviceId == null
    val localFile = if (isLocal) File(absolutePath) else null
    if (isLocal && (localFile == null || !localFile.exists())) return this

    val safeName = fileName ?: (if (isLocal) localFile!!.name else absolutePath.substringAfterLast('/'))
    val safeSize = if (isLocal) (localFile?.length() ?: 0L) else fileSize

    val encodedUri = TransferDropUri.build(
        sourceDeviceId = sourceDeviceId,
        absolutePath = if (isLocal) localFile!!.absolutePath else absolutePath,
        name = safeName,
        size = safeSize
    )

    val transferable = FileApexTransferable(
        localFiles = if (localFile != null) listOf(localFile) else emptyList(),
        payloadUri = encodedUri
    )

    return this.dragAndDropSource(
        drawDragDecoration = {
            drawRoundRect(
                color = androidx.compose.ui.graphics.Color(0xF00E2238),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f)
            )
            drawRoundRect(
                color = androidx.compose.ui.graphics.Color(0xFF00E5FF),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f)
            )
        }
    ) { _ ->
        ActiveDrag.sourcePath = absolutePath
        DragAndDropTransferData(
            transferable = DragAndDropTransferable(transferable),
            supportedActions = listOf(DragAndDropTransferAction.Copy)
        )
    }
}

/**
 * Drags staged Drop Files items out to a file manager: [files] is read when the drag starts, so it carries whatever is
 * selected then. The drag offers only Move or only Copy, so the file manager
 * does what the box's Copy or Move button says whatever keys are held; it writes the file itself. [drawDecoration]
 * draws the picture under the pointer; [onFinished] runs when the drag ends, so the box can let go of a moved file.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
internal fun Modifier.dropFilesDragOutSource(
    files: () -> List<File>,
    moves: Boolean,
    drawDecoration: DrawScope.() -> Unit,
    onFinished: () -> Unit
): Modifier =
    dragAndDropSource(drawDragDecoration = drawDecoration) { _ ->
        DragAndDropTransferData(
            transferable = DragAndDropTransferable(FileApexTransferable(localFiles = files(), payloadUri = null)),
            supportedActions = listOf(if (moves) DragAndDropTransferAction.Move else DragAndDropTransferAction.Copy),
            onTransferCompleted = { onFinished() }
        )
    }
