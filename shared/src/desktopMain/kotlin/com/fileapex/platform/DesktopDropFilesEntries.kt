package com.fileapex.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.i18n.AppI18n
import com.fileapex.ui.dnd.dropFilesDragOutSource
import java.io.File

@Composable
internal fun EmptyDropZone(isDragOver: Boolean) {
    // The hint about where files come from is only for the empty box: with files in it, each row has its own hint.
    Tip(AppI18n.t("dropbox_zone_tip"), modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(DesktopTrayStyle.Online.copy(alpha = if (isDragOver) 0.25f else 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.FileDownload, contentDescription = null, tint = DesktopTrayStyle.Online, modifier = Modifier.size(34.dp))
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = AppI18n.t("drag_drop_files_here"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun StagedEntryRow(entry: DesktopStagedEntry, selected: Boolean, dragOutMoves: Boolean, actions: DropFilesBoxActions) {
    val measurer = rememberTextMeasurer()
    val windowInfo = LocalWindowInfo.current
    val actionText = if (dragOutMoves) AppI18n.t("drop_files_move") else AppI18n.t("copy")
    val shape = RoundedCornerShape(12.dp)
    Tip(AppI18n.t("drop_files_drag_out_tip")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .clip(shape)
                .background(if (selected) DesktopTrayStyle.Online.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                .border(1.dp, if (selected) DesktopTrayStyle.Online else Color.Transparent, shape)
                .clickable {
                    val keys = windowInfo.keyboardModifiers
                    actions.onSelect(entry.path, keys.isMetaPressed || keys.isCtrlPressed, keys.isShiftPressed)
                }
                .dropFilesDragOutSource(
                    files = { actions.dragOutPaths(entry.path).map(::File) },
                    moves = dragOutMoves,
                    drawDecoration = {
                        val count = actions.dragOutPaths(entry.path).size
                        drawDragOutChip(measurer, if (count > 1) AppI18n.plural("files_count", count) else entry.name, actionText)
                    },
                    onFinished = { actions.onDraggedOut(actions.dragOutPaths(entry.path)) }
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (entry.isDirectory) DesktopTrayStyle.Folder.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                    contentDescription = null,
                    tint = if (entry.isDirectory) DesktopTrayStyle.Folder else DesktopTrayStyle.Muted,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(text = entry.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Tip(AppI18n.t("dropbox_remove_tip")) {
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).clickable { actions.onRemovePath(entry.path) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = AppI18n.t("dropbox_remove_tip"), tint = DesktopTrayStyle.Muted, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/** The picture under the pointer while a file is dragged out: its name and whether the drop copies or moves it. */
private fun DrawScope.drawDragOutChip(measurer: TextMeasurer, name: String, actionText: String) {
    val corner = CornerRadius(12.dp.toPx())
    drawRoundRect(color = DesktopTrayStyle.Card, cornerRadius = corner)
    drawRoundRect(color = DesktopTrayStyle.Online, cornerRadius = corner, style = Stroke(width = 2.dp.toPx()))
    val pad = 12.dp.toPx()
    val badge = measurer.measure(actionText, TextStyle(color = DesktopTrayStyle.Background, fontSize = 12.sp, fontWeight = FontWeight.Bold))
    val badgeWidth = badge.size.width + 16.dp.toPx()
    val badgeHeight = badge.size.height + 6.dp.toPx()
    val badgeLeft = size.width - pad - badgeWidth
    val badgeTop = (size.height - badgeHeight) / 2
    drawRoundRect(color = DesktopTrayStyle.Online, topLeft = Offset(badgeLeft, badgeTop), size = Size(badgeWidth, badgeHeight), cornerRadius = CornerRadius(badgeHeight / 2))
    drawText(badge, topLeft = Offset(badgeLeft + 8.dp.toPx(), badgeTop + 3.dp.toPx()))
    val nameWidth = (badgeLeft - pad * 2).coerceAtLeast(0f).toInt()
    val title = measurer.measure(
        name,
        TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        constraints = Constraints(maxWidth = nameWidth)
    )
    drawText(title, topLeft = Offset(pad, (size.height - title.size.height) / 2))
}
