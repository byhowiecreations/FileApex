package com.fileapex.ui.dnd

import com.fileapex.presentation.TransferDropUri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropSource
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
import androidx.compose.ui.platform.LocalDensity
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
actual fun Modifier.deviceFileDragSource(
    absolutePath: String?,
    sourceDeviceId: String?,
    fileName: String?,
    fileSize: Long,
    modifiedEpochMs: Long,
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
        size = safeSize,
        modifiedEpochMs = modifiedEpochMs
    )

    val transferable = FileApexTransferable(
        localFiles = if (localFile != null) listOf(localFile) else emptyList(),
        payloadUri = encodedUri
    )

    return this.composed {
        val textMeasurer = rememberTextMeasurer()
        val ext = safeName.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "FILE" }
        val shortName = if (safeName.length > 26) safeName.take(23) + "..." else safeName
        val extResult = textMeasurer.measure(
            text = ext,
            style = TextStyle(color = Color(0xFF061523), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        )
        val nameResult = textMeasurer.measure(
            text = shortName,
            style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            constraints = Constraints(maxWidth = with(LocalDensity.current) { 180.dp.roundToPx() })
        )
        dragAndDropSource(
            drawDragDecoration = {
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
            ActiveDrag.sourcePath = absolutePath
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
        DragAndDropTransferData(
            transferable = DragAndDropTransferable(FileApexTransferable(localFiles = files(), payloadUri = null)),
            supportedActions = listOf(if (moves) DragAndDropTransferAction.Move else DragAndDropTransferAction.Copy),
            onTransferCompleted = { onFinished() }
        )
    }
