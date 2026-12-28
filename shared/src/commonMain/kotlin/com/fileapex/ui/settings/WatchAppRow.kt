package com.fileapex.ui.settings

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.BriefToast
import com.fileapex.wear.WatchAppState
import com.fileapex.wear.openWatchAppInstall
import com.fileapex.wear.watchAppState
import kotlinx.coroutines.launch

/** Offers the watch app while a connected watch does not have it. Checked again when the window returns. */
@Composable
internal fun WatchAppRow() {
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val state by produceState(WatchAppState.NoWatch, windowFocused) { value = watchAppState() }
    if (state != WatchAppState.Missing) return
    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf(false) }
    HorizontalDivider()
    ListItem(
        headlineContent = { Text(stringRes("watch_app_title"), softWrap = true) },
        supportingContent = { Text(stringRes("watch_app_desc"), softWrap = true) },
        trailingContent = {
            TextButton(
                enabled = !opening,
                onClick = {
                    opening = true
                    scope.launch {
                        try {
                            BriefToast.show(AppI18n.t(if (openWatchAppInstall()) "watch_app_opened" else "watch_app_failed"))
                        } finally {
                            opening = false
                        }
                    }
                }
            ) { Text(stringRes("watch_app_install")) }
        }
    )
}
