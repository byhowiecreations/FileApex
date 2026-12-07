package com.fileapex.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.fileapex.i18n.stringRes
import com.fileapex.platform.DockProgressStyle
import com.fileapex.presentation.SettingsUiState
import com.fileapex.ui.SettingsScreenLayoutMode

/** The string keys of what the Dock icon would show right now: only the sources the person has turned on. */
internal fun dockIconSourceKeys(state: SettingsUiState): List<String> = listOfNotNull(
    "dock_icon_src_transfer".takeIf { state.fileTransferNotificationsEnabled },
    "dock_icon_src_bulletin".takeIf { state.notesNotificationsEnabled },
    "dock_icon_src_critical".takeIf { state.noticesEnabled },
    "dock_icon_src_update".takeIf { state.checkForUpdatesEnabled }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DockIconSettingsPage(
    state: SettingsUiState,
    layoutMode: SettingsScreenLayoutMode,
    onBack: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onStyle: (DockProgressStyle) -> Unit
) {
    SettingsPageShell(
        title = stringRes("dock_icon"),
        layoutMode = layoutMode,
        onBack = onBack
    ) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            ListItem(
                headlineContent = { Text(stringRes("dock_icon_show"), softWrap = true) },
                supportingContent = { Text(stringRes("dock_icon_desc"), softWrap = true) },
                trailingContent = { Switch(checked = state.dockIconEnabled, onCheckedChange = onToggle) }
            )
            val sources = dockIconSourceKeys(state)
            ListItem(
                headlineContent = { Text(stringRes("dock_icon_shows"), softWrap = true) },
                supportingContent = {
                    if (sources.isEmpty()) {
                        Text(stringRes("dock_icon_none"), softWrap = true)
                    } else {
                        Column { sources.forEach { Text(stringRes(it), softWrap = true) } }
                    }
                }
            )
            ListItem(
                headlineContent = { Text(stringRes("dock_icon_style"), softWrap = true) },
                supportingContent = { Text(stringRes("dock_icon_style_desc"), softWrap = true) }
            )
            listOf(
                DockProgressStyle.Bar to "dock_icon_style_bar",
                DockProgressStyle.Ring to "dock_icon_style_ring"
            ).forEach { (style, key) ->
                ListItem(
                    modifier = Modifier.clickable(enabled = state.dockIconEnabled) { onStyle(style) },
                    headlineContent = { Text(stringRes(key)) },
                    trailingContent = {
                        RadioButton(
                            selected = state.dockIconStyle == style,
                            onClick = { onStyle(style) },
                            enabled = state.dockIconEnabled
                        )
                    }
                )
            }
        }
    }
}
