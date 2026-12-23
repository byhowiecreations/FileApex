package com.fileapex.ui.settings

import com.fileapex.platform.formatDecimal
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.DropFilesDragMode
import com.fileapex.data.settings.DropFilesSettingsStore
import com.fileapex.data.settings.TrayMenuStyle
import com.fileapex.platform.dropFilesDragOpenSupported
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.ui.SettingsScreenLayoutMode
import kotlin.math.roundToInt

internal fun dropFilesDragModeLabelKey(mode: DropFilesDragMode): String = when (mode) {
    DropFilesDragMode.Off -> "off"
    DropFilesDragMode.Instantly -> "drop_files_open_instantly"
    DropFilesDragMode.OnShake -> "drop_files_open_on_shake"
    DropFilesDragMode.WithShift -> "drop_files_open_with_shift"
}

/** The Settings row's subtitle: how a drag opens the box on the Mac, the tray menu style elsewhere. */
@Composable
internal fun dropFilesRowSubtitle(): String {
    val settings = FileApexServices.settings
    val dragMode by settings.dropFiles.dragMode.collectAsState()
    val menuStyle by settings.dropFiles.trayMenuStyle.collectAsState()
    return stringRes(if (dropFilesDragOpenSupported()) dropFilesDragModeLabelKey(dragMode) else trayMenuStyleLabelKey(menuStyle))
}

private fun trayMenuStyleLabelKey(style: TrayMenuStyle): String = when (style) {
    TrayMenuStyle.Full -> "tray_menu_full"
    TrayMenuStyle.Simple -> "tray_menu_simple"
}

private fun trayMenuStyleDescKey(style: TrayMenuStyle): String = when (style) {
    TrayMenuStyle.Full -> "tray_menu_full_desc"
    TrayMenuStyle.Simple -> "tray_menu_simple_desc"
}

/** Seconds with one decimal in the reader's own number format, such as 1.5 or 1,5. */
private fun waitLabel(delayMs: Int): String = AppI18n.t("drop_files_wait_value", formatDecimal(delayMs / 1000.0, 1))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DropFilesSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    val settings = FileApexServices.settings
    val mode by settings.dropFiles.dragMode.collectAsState()
    val delayMs by settings.dropFiles.showDelayMs.collectAsState()
    val closeWhenDragEnds by settings.dropFiles.closeWhenDragEndsElsewhere.collectAsState()
    val menuStyle by settings.dropFiles.trayMenuStyle.collectAsState()

    SettingsPageShell(
        title = stringRes("drop_files"),
        layoutMode = layoutMode,
        onBack = onBack
    ) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            ListItem(
                headlineContent = { Text(stringRes("tray_menu_style"), softWrap = true) },
                supportingContent = { Text(stringRes("tray_menu_style_desc"), softWrap = true) }
            )
            TrayMenuStyle.entries.forEach { option ->
                ListItem(
                    modifier = Modifier.clickable { settings.dropFiles.setTrayMenuStyle(option) },
                    headlineContent = { Text(stringRes(trayMenuStyleLabelKey(option))) },
                    supportingContent = { Text(stringRes(trayMenuStyleDescKey(option)), softWrap = true) },
                    trailingContent = {
                        RadioButton(selected = menuStyle == option, onClick = { settings.dropFiles.setTrayMenuStyle(option) })
                    }
                )
            }
            if (dropFilesDragOpenSupported()) DragOpenSettings(mode, delayMs, closeWhenDragEnds)
        }
    }
}

@Composable
private fun DragOpenSettings(mode: DropFilesDragMode, delayMs: Int, closeWhenDragEnds: Boolean) {
    val settings = FileApexServices.settings
    var dragging by remember { mutableFloatStateOf(delayMs.toFloat()) }
    LaunchedEffect(delayMs) { dragging = delayMs.toFloat() }
    Column {
        ListItem(
            headlineContent = { Text(stringRes("drop_files_open_on_drag"), softWrap = true) },
            supportingContent = { Text(stringRes("drop_files_open_on_drag_desc"), softWrap = true) }
        )
        DropFilesDragMode.entries.forEach { option ->
            ListItem(
                modifier = Modifier.clickable { settings.dropFiles.setDragMode(option) },
                headlineContent = { Text(stringRes(dropFilesDragModeLabelKey(option))) },
                trailingContent = {
                    RadioButton(selected = mode == option, onClick = { settings.dropFiles.setDragMode(option) })
                }
            )
        }
        if (mode == DropFilesDragMode.Instantly) {
            ListItem(
                headlineContent = { Text(stringRes("drop_files_wait"), softWrap = true) },
                supportingContent = { Text(stringRes("drop_files_wait_desc"), softWrap = true) }
            )
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Slider(
                    value = dragging,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = { settings.dropFiles.setShowDelayMs(dragging.roundToInt()) },
                    valueRange = 0f..DropFilesSettingsStore.SHOW_DELAY_MAX_MS.toFloat(),
                    steps = DropFilesSettingsStore.SHOW_DELAY_MAX_MS / DropFilesSettingsStore.SHOW_DELAY_STEP_MS - 1,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = waitLabel(DropFilesSettingsStore.snapDelay(dragging.roundToInt())),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 12.dp).width(64.dp)
                )
            }
        }
        if (mode != DropFilesDragMode.Off) {
            ListItem(
                modifier = Modifier.clickable { settings.dropFiles.setCloseWhenDragEndsElsewhere(!closeWhenDragEnds) },
                headlineContent = { Text(stringRes("drop_files_close_when_drag_ends"), softWrap = true) },
                supportingContent = { Text(stringRes("drop_files_close_when_drag_ends_desc"), softWrap = true) },
                trailingContent = {
                    Switch(checked = closeWhenDragEnds, onCheckedChange = settings.dropFiles::setCloseWhenDragEndsElsewhere)
                }
            )
        }
    }
}
