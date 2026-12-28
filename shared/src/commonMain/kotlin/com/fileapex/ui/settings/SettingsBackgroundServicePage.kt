package com.fileapex.ui.settings

import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptScroll
import kotlinx.coroutines.IO
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.BackgroundServiceChange
import com.fileapex.di.FileApexServices
import com.fileapex.platform.BackgroundServiceControl
import com.fileapex.ui.SettingsScreenLayoutMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BackgroundServiceSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    val closeToTray by FileApexServices.settings.desktop.closeToTray.collectAsState()
    var on by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var askRestart by rememberKept("ask-restart") { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { on = withContext(Dispatchers.IO) { BackgroundServiceControl.handler?.isOn() == true } }
    SettingsPageShell(title = stringRes("background_service"), layoutMode = layoutMode, onBack = onBack) { contentModifier ->
        Column(modifier = contentModifier.fillMaxSize().verticalScroll(rememberKeptScroll())) {
            Text(
                text = stringRes("background_service_page_intro"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (BackgroundServiceControl.available) {
                ListItem(
                    headlineContent = { Text(stringRes("background_service_switch"), softWrap = true) },
                    supportingContent = { Text(stringRes("background_service_desc")) },
                    trailingContent = {
                        Switch(checked = on, onCheckedChange = { wanted ->
                            scope.launch {
                                val change = withContext(Dispatchers.IO) { BackgroundServiceControl.handler?.setOn(wanted) }
                                on = withContext(Dispatchers.IO) { BackgroundServiceControl.handler?.isOn() == true }
                                when (change) {
                                    BackgroundServiceChange.NeedsRestart -> { note = AppI18n.t("background_service_next_start"); askRestart = true }
                                    BackgroundServiceChange.Applied -> note = if (wanted) null else AppI18n.t("background_service_off_note")
                                    is BackgroundServiceChange.Failed -> note = AppI18n.t("background_service_failed", change.reason)
                                    null -> Unit
                                }
                            }
                        })
                    }
                )
            }
            ListItem(
                headlineContent = { Text(stringRes("close_to_tray_switch"), softWrap = true) },
                supportingContent = { Text(stringRes("close_to_tray_desc")) },
                trailingContent = { Switch(checked = closeToTray, onCheckedChange = { FileApexServices.settings.desktop.setCloseToTray(it) }) }
            )
            note?.let {
                Text(
                    text = it,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (askRestart) {
        AlertDialog(
            onDismissRequest = { askRestart = false },
            title = { Text(stringRes("background_service_restart_title")) },
            text = { Text(stringRes("background_service_restart_body")) },
            confirmButton = {
                TextButton(onClick = {
                    askRestart = false
                    scope.launch {
                        if (withContext(Dispatchers.IO) { BackgroundServiceControl.handler?.restartNow() } != true) {
                            note = AppI18n.t("background_service_failed", "restart")
                        }
                    }
                }) { Text(stringRes("background_service_restart_now")) }
            },
            dismissButton = { TextButton(onClick = { askRestart = false }) { Text(stringRes("background_service_restart_later")) } }
        )
    }
}
