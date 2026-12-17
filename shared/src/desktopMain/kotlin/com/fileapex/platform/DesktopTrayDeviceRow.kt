package com.fileapex.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.i18n.AppI18n
import com.fileapex.presentation.DeviceIconKind
import com.fileapex.ui.deviceIconVector

/** One device in the tray menus: type icon, name, online state and battery, with Clipboard and Browse buttons when [showsActions]. */
@Composable
internal fun TrayDeviceRow(
    device: DesktopTrayDeviceSnapshot,
    isSelected: Boolean,
    onClick: (isCtrlPressed: Boolean) -> Unit,
    onSendClipboard: () -> Unit,
    onBrowse: () -> Unit,
    showsActions: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isFriend = isFriendTrayId(device.id)

    val rowBg = when {
        isSelected -> DesktopTrayStyle.Accent.copy(alpha = 0.28f)
        isHovered -> Color.White.copy(alpha = 0.07f)
        else -> DesktopTrayStyle.Card.copy(alpha = 0.55f)
    }
    val rowBorder = if (isSelected) DesktopTrayStyle.Accent else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(TRAY_ROW_HEIGHT_DP.dp - 4.dp)
            .alpha(if (device.isOnline) 1f else 0.55f)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .border(1.dp, rowBorder, RoundedCornerShape(10.dp))
            .hoverable(interactionSource)
            .pointerInput(device.id) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Release) {
                            val change = event.changes.firstOrNull()
                            if (change != null && !change.isConsumed) {
                                change.consume()
                                onClick(event.keyboardModifiers.isCtrlPressed)
                            }
                        }
                    }
                }
            }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Tip(AppI18n.t(device.iconKey)) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (device.isOnline) DesktopTrayStyle.Online.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = trayIconVector(device.iconKind),
                    contentDescription = null,
                    tint = if (device.isOnline) DesktopTrayStyle.Online else DesktopTrayStyle.Muted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Tip(AppI18n.t("tray_row_tip", device.name)) {
                Text(
                    text = device.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tip(AppI18n.t(if (device.isOnline) "tray_online_tip" else "tray_offline_tip")) {
                    Text(
                        text = if (device.isOnline) AppI18n.t("online") else AppI18n.t("offline"),
                        color = if (device.isOnline) DesktopTrayStyle.Muted else DesktopTrayStyle.Offline,
                        fontSize = 12.sp
                    )
                }
                if (device.batteryText.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Tip(AppI18n.t("tray_battery_tip")) { BatteryPill(device.batteryText, device.batteryTone) }
                }
            }
        }
        if (showsActions && !isFriend) {
            RowIconButton(
                icon = Icons.Default.ContentPaste,
                description = AppI18n.t(if (device.isOnline) "tray_send_clipboard_tip" else "tray_send_clipboard_offline_tip"),
                enabled = device.isOnline,
                onClick = onSendClipboard
            )
            Spacer(modifier = Modifier.width(4.dp))
            RowIconButton(
                icon = Icons.Default.Folder,
                description = AppI18n.t(if (device.isOnline) "tray_browse_tip" else "tray_browse_offline_tip"),
                enabled = device.isOnline,
                onClick = onBrowse
            )
        }
    }
}

@Composable
private fun RowIconButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Tip(description) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .alpha(if (enabled) 1f else 0.35f)
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun BatteryPill(text: String, tone: String) {
    val color = when (tone) {
        TrayBatteryTone.Good.name -> DesktopTrayStyle.Online
        TrayBatteryTone.Low.name -> DesktopTrayStyle.Warning
        else -> DesktopTrayStyle.Offline
    }
    Box(
        modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(color.copy(alpha = 0.2f)).padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(text = text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private fun trayIconVector(kind: String): ImageVector =
    if (kind == FRIEND_ICON_KIND) {
        Icons.Default.Person
    } else {
        deviceIconVector(DeviceIconKind.entries.firstOrNull { it.name == kind } ?: DeviceIconKind.AndroidPhone)
    }
