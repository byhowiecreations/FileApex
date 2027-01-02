package com.fileapex.ui.dnd

import com.fileapex.domain.model.RemoteFileItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.draganddrop.DragAndDropTransferable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** Files of this computer that still exist, or links to what is on another device; null when nothing is left to drag. */
internal fun fileDragTransferable(items: List<RemoteFileItem>, sourceDeviceId: String?): Transferable? {
    val carried = if (sourceDeviceId == null) items.filter { File(it.absolutePath).exists() } else items
    if (carried.isEmpty()) return null
    return FileApexTransferable(
        localFiles = if (sourceDeviceId == null) carried.map { File(it.absolutePath) } else emptyList(),
        payloadUri = dragLinksOf(carried, sourceDeviceId)
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
internal actual fun Modifier.dragSourceOf(
    item: RemoteFileItem,
    sourceDeviceId: String?,
    dragged: () -> List<RemoteFileItem>
): Modifier {
    if (item.absolutePath.isBlank()) return this

    return this.composed {
        val textMeasurer = rememberTextMeasurer()
        val current by rememberUpdatedState(dragged)
        dragAndDropSource(
            drawDragDecoration = {
                val name = item.name.ifBlank { item.absolutePath.substringAfterLast('/') }
                val count = current().size
                val extResult = textMeasurer.measure(
                    text = if (count > 1) count.toString() else name.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "FILE" },
                    style = TextStyle(color = Color(0xFF061523), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                )
                val nameResult = textMeasurer.measure(
                    text = if (name.length > 26) name.take(23) + "..." else name,
                    style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                    constraints = Constraints(maxWidth = 180.dp.roundToPx())
                )
                val badgeW = (extResult.size.width + 14.dp.toPx()).coerceAtLeast(38.dp.toPx())
                val cardH = 38.dp.toPx()
                val plusR = 9.dp.toPx()
                val arm = 4.dp.toPx()
                val padX = 10.dp.toPx()
                val gap = 8.dp.toPx()
                val badgeH = 22.dp.toPx()
                val contentW = (padX + badgeW + gap + nameResult.size.width + gap + plusR * 2f + padX)
                    .coerceAtMost(size.width.coerceAtLeast(220.dp.toPx()))
                val cardSize = Size(contentW, cardH)
                drawRoundRect(
                    color = Color(0xE610243A),
                    size = cardSize,
                    cornerRadius = CornerRadius(10.dp.toPx())
                )
                drawRoundRect(
                    color = Color(0xFF00E5FF),
                    size = cardSize,
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx())
                )
                val badgeTop = (cardH - badgeH) / 2f
                drawRoundRect(
                    color = Color(0xFF00E5FF),
                    topLeft = Offset(padX, badgeTop),
                    size = Size(badgeW, badgeH),
                    cornerRadius = CornerRadius(5.dp.toPx())
                )
                drawText(
                    extResult,
                    topLeft = Offset(
                        padX + (badgeW - extResult.size.width) / 2f,
                        badgeTop + (badgeH - extResult.size.height) / 2f
                    )
                )
                drawText(
                    nameResult,
                    topLeft = Offset(
                        padX + badgeW + gap,
                        (cardH - nameResult.size.height) / 2f
                    )
                )
                val cx = contentW - padX - plusR
                val cy = cardH / 2f
                drawCircle(color = Color(0xFF22C55E), radius = plusR, center = Offset(cx, cy))
                drawLine(Color.White, Offset(cx - arm, cy), Offset(cx + arm, cy), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.White, Offset(cx, cy - arm), Offset(cx, cy + arm), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        ) { _ ->
            val items = current()
            val transferable = fileDragTransferable(items, sourceDeviceId) ?: return@dragAndDropSource null
            ActiveDrag.sourcePaths = items.mapTo(HashSet()) { it.absolutePath }
            DragAndDropTransferData(
                transferable = DragAndDropTransferable(transferable),
                supportedActions = listOf(DragAndDropTransferAction.Copy)
            )
        }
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
        ActiveDrag.copies = !moves
        DragAndDropTransferData(
            transferable = DragAndDropTransferable(FileApexTransferable(localFiles = files(), payloadUri = null)),
            supportedActions = listOf(if (moves) DragAndDropTransferAction.Move else DragAndDropTransferAction.Copy),
            onTransferCompleted = {
                ActiveDrag.copies = false
                onFinished()
            }
        )
    }
