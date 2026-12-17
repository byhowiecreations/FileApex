package com.fileapex.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.data.settings.TrayMenuStyle
import com.fileapex.i18n.AppI18n

internal const val TRAY_PICKER_MOST_ROWS = 12

/** Which list the Simple menu shows after Clipboard or Browse was clicked. */
enum class TrayPick { Clipboard, Browse }

@Composable
internal fun SimpleMenuBody(
    devices: List<DesktopTrayDeviceSnapshot>,
    checkingBatteries: Boolean,
    onPick: (TrayPick?) -> Unit,
    onOpenDropFiles: () -> Unit,
    onCheckBatteries: () -> Unit
) {
    val hasDevices = trayPickerDevices(devices, "").isNotEmpty()
    if (!hasDevices) NoDevicesText()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Default.ContentPaste, AppI18n.t("tray_clipboard"), AppI18n.t("tray_pick_clipboard"), hasDevices) { onPick(TrayPick.Clipboard) }
        ActionTile(Icons.Default.Folder, AppI18n.t("tray_browse"), AppI18n.t("tray_pick_browse"), hasDevices) { onPick(TrayPick.Browse) }
        ActionTile(Icons.Default.MoveToInbox, AppI18n.t("drop_files"), AppI18n.t("tray_drop_files_tip"), true, onOpenDropFiles)
    }
    if (trayShowsCheckBatteries(TrayMenuStyle.Simple, devices)) {
        Spacer(modifier = Modifier.height(10.dp))
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FooterButton(Icons.Default.BatteryFull, AppI18n.t("check_batteries"), AppI18n.t("tray_check_batteries_tip"), !checkingBatteries, onCheckBatteries)
        }
    }
}

@Composable
private fun RowScope.ActionTile(icon: ImageVector, label: String, tip: String, enabled: Boolean, onClick: () -> Unit) {
    Box(modifier = Modifier.weight(1f)) {
        Tip(tip) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .alpha(if (enabled) 1f else 0.4f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(DesktopTrayStyle.Card.copy(alpha = 0.55f))
                    .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled, onClick = onClick),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.height(5.dp))
                Text(text = label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The Simple menu's device list for Clipboard or Browse: search on top, online devices first, offline ones greyed. */
@Composable
internal fun TrayDevicePicker(
    pick: TrayPick,
    devices: List<DesktopTrayDeviceSnapshot>,
    onBack: () -> Unit,
    onChoose: (DesktopTrayDeviceSnapshot) -> Unit
) {
    var query by remember(pick) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(pick) { focus.requestFocus() }
    val shown = trayPickerDevices(devices, query)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tip(AppI18n.t("back")) {
            Box(
                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = AppI18n.t("back"), tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = AppI18n.t(if (pick == TrayPick.Clipboard) "tray_pick_clipboard" else "tray_pick_browse"),
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
            cursorBrush = SolidColor(Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Escape -> {
                            onBack()
                            true
                        }
                        Key.Enter -> {
                            shown.firstOrNull { it.isOnline }?.let(onChoose)
                            true
                        }
                        else -> false
                    }
                }
        )
        if (query.isEmpty()) {
            Text(
                text = AppI18n.t("dropbox_search_devices"),
                color = DesktopTrayStyle.Muted,
                fontSize = 13.sp,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    if (shown.isEmpty()) {
        Text(
            text = AppI18n.t("dropbox_no_matching_devices"),
            color = DesktopTrayStyle.Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(vertical = 8.dp)
        )
    } else {
        Column(
            modifier = Modifier.heightIn(max = (TRAY_ROW_HEIGHT_DP * TRAY_PICKER_MOST_ROWS).dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            shown.forEach { device ->
                TrayDeviceRow(
                    device = device,
                    isSelected = false,
                    onClick = { if (device.isOnline) onChoose(device) },
                    onSendClipboard = {},
                    onBrowse = {},
                    showsActions = false
                )
            }
        }
    }
}
