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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.i18n.AppI18n
import com.fileapex.ui.dnd.deviceFileDropTarget
import com.fileapex.ui.dnd.dropFilesDragOutSource
import java.io.File

/** What the Drop Files box shows. */
internal data class DropFilesBoxUi(
    val entries: List<DesktopStagedEntry>,
    val selectedPaths: Set<String>,
    val destinationText: String,
    val hasTargets: Boolean,
    val devices: List<DesktopTrayDeviceSnapshot>,
    val targetIds: List<String>,
    val isPickerOpen: Boolean,
    val isSending: Boolean,
    val isPinned: Boolean,
    val isDragOver: Boolean,
    val dragOutMoves: Boolean
)

internal class DropFilesBoxActions(
    val onTogglePin: () -> Unit,
    val onPickerOpenChange: (Boolean) -> Unit,
    val onToggleTarget: (String) -> Unit,
    val onDragOverChange: (Boolean) -> Unit,
    val onFilesDropped: (List<String>) -> Unit,
    val onRemovePath: (String) -> Unit,
    /** A click on a file: [toggle] with Command or Control, [range] with Shift. */
    val onSelect: (path: String, toggle: Boolean, range: Boolean) -> Unit,
    /** The files a drag that starts on this one carries. */
    val dragOutPaths: (String) -> List<String>,
    val onDraggedOut: (List<String>) -> Unit,
    val onDragOutMovesChange: (Boolean) -> Unit,
    val onCancel: () -> Unit,
    val onSend: () -> Unit
)

/** The Drop Files box: device picker, pin, a drop zone that turns into the staged files, Copy or Move, Cancel and Send. */
@Composable
internal fun DropFilesBoxContent(ui: DropFilesBoxUi, actions: DropFilesBoxActions) = RedrawOnLanguageChange {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DesktopTrayStyle.BackgroundTop, DesktopTrayStyle.Background)))
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            DropFilesHeader(ui, actions)
            Spacer(modifier = Modifier.height(12.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                DropZone(ui, actions)
                if (ui.isPickerOpen) DevicePicker(ui, actions)
            }
            Spacer(modifier = Modifier.height(14.dp))
            DropFilesFooter(ui, actions)
        }
    }
}

@Composable
private fun DropFilesHeader(ui: DropFilesBoxUi, actions: DropFilesBoxActions) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.weight(1f)) {
            Tip(AppI18n.t("dropbox_destination_tip")) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(DesktopTrayStyle.Online.copy(alpha = if (ui.hasTargets) 0.14f else 0.24f))
                        .clickable { actions.onPickerOpenChange(!ui.isPickerOpen) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = DesktopTrayStyle.Online, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = ui.destinationText,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(Icons.Default.ExpandMore, contentDescription = null, tint = DesktopTrayStyle.Muted, modifier = Modifier.size(16.dp))
                }
            }
        }
        val pinTip = if (ui.isPinned) AppI18n.t("unpin_drop_box") else AppI18n.t("pin_drop_box")
        Tip(pinTip) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (ui.isPinned) DesktopTrayStyle.Accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.06f))
                    .clickable(onClick = actions.onTogglePin),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PushPin, contentDescription = pinTip, tint = if (ui.isPinned) Color.White else DesktopTrayStyle.Muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Search plus one checkbox per paired device, laid over the drop zone so it never leaves the box. */
@Composable
private fun DevicePicker(ui: DropFilesBoxUi, actions: DropFilesBoxActions) {
    var query by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .background(DesktopTrayStyle.Card)
            .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        if (ui.devices.isEmpty()) {
            PickerNote(AppI18n.t("no_paired_devices"))
            return@Column
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = DesktopTrayStyle.Muted, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(AppI18n.t("dropbox_search_devices"), color = DesktopTrayStyle.Muted, fontSize = 13.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(DesktopTrayStyle.Online),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        val matches = DesktopDropBoxStagingState.matchingDevices(ui.devices, query)
        if (matches.isEmpty()) {
            PickerNote(AppI18n.t("dropbox_no_matching_devices"))
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(matches, key = { it.id }) { device -> DeviceChoiceRow(device, device.id in ui.targetIds, actions.onToggleTarget) }
            }
        }
    }
}

@Composable
private fun PickerNote(text: String) {
    Text(text = text, color = DesktopTrayStyle.Muted, fontSize = 13.sp, modifier = Modifier.padding(6.dp))
}

@Composable
private fun DeviceChoiceRow(device: DesktopTrayDeviceSnapshot, chosen: Boolean, onToggle: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (chosen) DesktopTrayStyle.Online.copy(alpha = 0.10f) else Color.Transparent)
            .clickable { onToggle(device.id) }
            .height(DesktopDropBoxBoundsStore.PICKER_ROW_PX.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (chosen) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
            contentDescription = null,
            tint = if (chosen) DesktopTrayStyle.Online else DesktopTrayStyle.Muted,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(if (device.isOnline) DesktopTrayStyle.Online else Color.White.copy(alpha = 0.25f)))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = device.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DropZone(ui: DropFilesBoxUi, actions: DropFilesBoxActions) {
    val zoneColor = if (ui.isDragOver) DesktopTrayStyle.Online else DesktopTrayStyle.Muted.copy(alpha = 0.55f)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(if (ui.isDragOver) DesktopTrayStyle.Online.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.04f))
            .drawBehind {
                drawRoundRect(
                    color = zoneColor,
                    cornerRadius = CornerRadius(18.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f)))
                )
            }
            .deviceFileDropTarget(onHoverChange = actions.onDragOverChange, onFilesDropped = actions.onFilesDropped)
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        if (ui.entries.isEmpty()) {
            EmptyDropZone(ui.isDragOver)
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Text(
                    text = AppI18n.plural("n_files_ready", ui.entries.size, ui.entries.size.toString()),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
                val listState = rememberLazyListState()
                Row(modifier = Modifier.weight(1f)) {
                    LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ui.entries, key = { it.path }) { entry ->
                            StagedEntryRow(entry, entry.path in ui.selectedPaths, ui.dragOutMoves, actions)
                        }
                    }
                    VerticalScrollbar(
                        adapter = rememberScrollbarAdapter(listState),
                        modifier = Modifier.fillMaxHeight().padding(start = 4.dp),
                        style = ScrollbarStyle(
                            minimalHeight = 24.dp,
                            thickness = 6.dp,
                            shape = RoundedCornerShape(3.dp),
                            hoverDurationMillis = 300,
                            unhoverColor = Color.White.copy(alpha = 0.35f),
                            hoverColor = Color.White.copy(alpha = 0.6f)
                        )
                    )
                }
                if (ui.isSending) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = DesktopTrayStyle.Online,
                        trackColor = Color.White.copy(alpha = 0.1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DropFilesFooter(ui: DropFilesBoxUi, actions: DropFilesBoxActions) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Tip(AppI18n.t("dropbox_cancel_tip"), modifier = Modifier.weight(1f)) {
            FooterButton(text = AppI18n.t("cancel"), onClick = actions.onCancel)
        }
        val moveTip = if (ui.dragOutMoves) AppI18n.t("drop_files_drag_out_move_tip") else AppI18n.t("drop_files_drag_out_copy_tip")
        Tip(moveTip, modifier = Modifier.weight(1f)) {
            FooterButton(
                text = if (ui.dragOutMoves) AppI18n.t("drop_files_move") else AppI18n.t("copy"),
                icon = if (ui.dragOutMoves) Icons.AutoMirrored.Filled.DriveFileMove else Icons.Default.ContentCopy,
                onClick = { actions.onDragOutMovesChange(!ui.dragOutMoves) }
            )
        }
        if (ui.entries.isNotEmpty()) {
            Box(modifier = Modifier.weight(1.3f)) {
                Tip(AppI18n.t("dropbox_send_tip")) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .alpha(if (ui.isSending) 0.6f else 1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(DesktopTrayStyle.Accent)
                            .clickable(enabled = !ui.isSending, onClick = actions.onSend),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (ui.isSending) AppI18n.t("sending_short") else AppI18n.t("send"),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FooterButton(text: String, onClick: () -> Unit, icon: ImageVector? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = DesktopTrayStyle.Muted, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(text = text, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EmptyDropZone(isDragOver: Boolean) {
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
private fun StagedEntryRow(entry: DesktopStagedEntry, selected: Boolean, dragOutMoves: Boolean, actions: DropFilesBoxActions) {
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
