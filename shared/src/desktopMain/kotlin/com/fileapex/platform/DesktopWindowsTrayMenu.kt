package com.fileapex.platform

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PushPin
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.data.settings.TrayMenuStyle
import com.fileapex.i18n.AppI18n

internal const val TRAY_COLUMN_WIDTH_DP = 300
internal const val TRAY_ROW_HEIGHT_DP = 52
internal const val TRAY_CHROME_HEIGHT_DP = 150
internal const val TRAY_COLUMN_GAP_DP = 8
internal const val TRAY_PADDING_DP = 12

/** Total width of the flyout for [columns] columns of devices. */
internal fun trayMenuWidthDp(columns: Int): Int =
    TRAY_COLUMN_WIDTH_DP * columns + TRAY_COLUMN_GAP_DP * (columns - 1) + TRAY_PADDING_DP * 2

/**
 * The Windows and Linux tray flyout. Full: app header with Post, Quit and Open, paired devices as tiles (type icon,
 * clipboard and browse buttons, greyed when offline), Ctrl-click to pick several, Check Batteries and Drop Files.
 * Devices flow into extra columns when the list is taller than the screen, so the flyout never scrolls.
 * Simple: Clipboard, Browse and Drop Files buttons; Clipboard and Browse open the device list ([pick]).
 */
@Composable
fun DesktopWindowsTrayMenu(
    devices: List<DesktopTrayDeviceSnapshot>,
    selectedDeviceIds: Set<String>,
    columns: Int,
    checkingBatteries: Boolean,
    style: TrayMenuStyle,
    pick: TrayPick?,
    onPick: (TrayPick?) -> Unit,
    onOpenDropFiles: () -> Unit,
    onDeviceClick: (DesktopTrayDeviceSnapshot) -> Unit,
    onDeviceCtrlClick: (DesktopTrayDeviceSnapshot) -> Unit,
    onSendClipboard: (DesktopTrayDeviceSnapshot) -> Unit,
    onBrowse: (DesktopTrayDeviceSnapshot) -> Unit,
    onPostNote: (String) -> Unit,
    onCheckBatteries: () -> Unit,
    onSendMulti: () -> Unit,
    onLaunchApp: () -> Unit,
    onQuitApp: () -> Unit,
    modifier: Modifier = Modifier,
    startWithNoteOpen: Boolean = false
) = RedrawOnLanguageChange {
    val appIcon = remember { loadTrayAppIcon() }
    var noteOpen by remember { mutableStateOf(startWithNoteOpen) }
    val simple = style == TrayMenuStyle.Simple
    Box(
        modifier = modifier
            .width(trayMenuWidthDp(if (simple) 1 else columns).dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(DesktopTrayStyle.BackgroundTop, DesktopTrayStyle.Background)))
            .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(TRAY_PADDING_DP.dp)) {
            TrayHeader(appIcon, onPostToggle = { noteOpen = !noteOpen }, onLaunchApp = onLaunchApp, onQuitApp = onQuitApp)
            if (noteOpen) {
                Spacer(modifier = Modifier.height(10.dp))
                NoteComposer(onPost = { text ->
                    noteOpen = false
                    onPostNote(text)
                })
            }
            Spacer(modifier = Modifier.height(10.dp))
            when {
                simple && pick != null -> TrayDevicePicker(
                    pick = pick,
                    devices = devices,
                    onBack = { onPick(null) },
                    onChoose = { device -> if (pick == TrayPick.Clipboard) onSendClipboard(device) else onBrowse(device) }
                )
                simple -> SimpleMenuBody(devices, checkingBatteries, onPick, onOpenDropFiles, onCheckBatteries)
                else -> FullMenuBody(
                    devices, selectedDeviceIds, columns, checkingBatteries,
                    onDeviceClick, onDeviceCtrlClick, onSendClipboard, onBrowse, onCheckBatteries, onOpenDropFiles, onSendMulti
                )
            }
        }
    }
}

@Composable
internal fun NoDevicesText() {
    Text(
        text = AppI18n.t("no_paired_devices"),
        color = DesktopTrayStyle.Muted,
        fontSize = 12.sp,
        modifier = Modifier.padding(vertical = 12.dp)
    )
}

@Composable
private fun FullMenuBody(
    devices: List<DesktopTrayDeviceSnapshot>,
    selectedDeviceIds: Set<String>,
    columns: Int,
    checkingBatteries: Boolean,
    onDeviceClick: (DesktopTrayDeviceSnapshot) -> Unit,
    onDeviceCtrlClick: (DesktopTrayDeviceSnapshot) -> Unit,
    onSendClipboard: (DesktopTrayDeviceSnapshot) -> Unit,
    onBrowse: (DesktopTrayDeviceSnapshot) -> Unit,
    onCheckBatteries: () -> Unit,
    onOpenDropFiles: () -> Unit,
    onSendMulti: () -> Unit
) {
    if (devices.isEmpty()) {
        NoDevicesText()
    } else {
        val perColumn = (devices.size + columns - 1) / columns
        Row(horizontalArrangement = Arrangement.spacedBy(TRAY_COLUMN_GAP_DP.dp)) {
            devices.chunked(perColumn).forEach { columnDevices ->
                Column(modifier = Modifier.width(TRAY_COLUMN_WIDTH_DP.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    columnDevices.forEach { device ->
                        TrayDeviceRow(
                            device = device,
                            isSelected = device.id in selectedDeviceIds,
                            onClick = { isCtrl -> if (isCtrl) onDeviceCtrlClick(device) else onDeviceClick(device) },
                            onSendClipboard = { onSendClipboard(device) },
                            onBrowse = { onBrowse(device) }
                        )
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FooterButton(Icons.Default.BatteryFull, AppI18n.t("check_batteries"), AppI18n.t("tray_check_batteries_tip"), !checkingBatteries, onCheckBatteries)
        FooterButton(Icons.Default.MoveToInbox, AppI18n.t("drop_files"), AppI18n.t("tray_drop_files_tip"), true, onOpenDropFiles)
        if (selectedDeviceIds.size > 1) {
            Box(modifier = Modifier.weight(1f)) {
                Tip(AppI18n.t("tray_send_multi_tip")) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DesktopTrayStyle.Accent)
                            .clickable(onClick = onSendMulti),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = AppI18n.t("send_to_n_devices", selectedDeviceIds.size),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
    Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        Tip(AppI18n.t("tray_multi_select_tip")) {
            Text(
                text = AppI18n.t("ctrl_click_multi_select"),
                color = DesktopTrayStyle.Muted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun TrayHeader(appIcon: ImageBitmap?, onPostToggle: () -> Unit, onLaunchApp: () -> Unit, onQuitApp: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Tip(AppI18n.t("tray_app_tip")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (appIcon != null) {
                    Image(
                        bitmap = appIcon,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(text = "FileApex", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        HeaderAction(Icons.Default.PushPin, AppI18n.t("tray_post"), AppI18n.t("tray_post_tip"), onPostToggle)
        HeaderAction(Icons.Default.PowerSettingsNew, AppI18n.t("tray_quit"), AppI18n.t("quit_application"), onQuitApp)
        HeaderAction(Icons.AutoMirrored.Filled.OpenInNew, AppI18n.t("tray_open"), AppI18n.t("launch_full_app"), onLaunchApp)
    }
}

@Composable
private fun HeaderAction(icon: ImageVector, label: String, tip: String, onClick: () -> Unit) {
    Tip(tip) {
        Column(
            modifier = Modifier.width(48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(imageVector = icon, contentDescription = tip, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(text = label, color = DesktopTrayStyle.Muted, fontSize = 10.sp, maxLines = 1)
        }
    }
}

@Composable
private fun NoteComposer(onPost: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .focusRequester(focus)
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.Enter && event.type == KeyEventType.KeyDown) {
                            onPost(text)
                            true
                        } else {
                            false
                        }
                    }
            )
            if (text.isEmpty()) {
                Text(
                    text = AppI18n.t("tray_post_hint"),
                    color = DesktopTrayStyle.Muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(DesktopTrayStyle.Accent)
                .clickable { onPost(text) }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text = AppI18n.t("tray_post"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun FooterButton(icon: ImageVector, label: String, tip: String, enabled: Boolean, onClick: () -> Unit) = Tip(tip) {
    Row(
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.6f)
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = DesktopTrayStyle.Muted, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, color = Color.White, fontSize = 12.sp, maxLines = 1)
    }
}

private fun loadTrayAppIcon(): ImageBitmap? =
    (DesktopAppIcon.loadTrayImage() as? java.awt.image.BufferedImage)?.toComposeImageBitmap()

/** A small dark hint that appears after the pointer rests on [content]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Tip(text: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = {
            Box(
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(DesktopTrayStyle.Tooltip)
                    .border(1.dp, DesktopTrayStyle.Border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(text = text, color = Color.White, fontSize = 12.sp)
            }
        },
        modifier = modifier,
        delayMillis = 450,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 18.dp)),
        content = content
    )
}
