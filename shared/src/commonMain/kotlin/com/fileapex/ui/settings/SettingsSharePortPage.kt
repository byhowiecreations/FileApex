package com.fileapex.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.SharePortControl
import com.fileapex.platform.SharePortResult
import com.fileapex.ui.SettingsScreenLayoutMode
import com.fileapex.ui.keepFocusAcrossLayouts
import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptField
import com.fileapex.ui.rememberKeptScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SharePortSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    var current by remember { mutableStateOf<Int?>(null) }
    var draft by rememberKept("draft") { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<SharePortResult?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val port = withContext(Dispatchers.IO) { SharePortControl.handler?.current() }
        current = port
        draft = port?.toString().orEmpty()
    }
    val requested = draft.trim().toIntOrNull()
    SettingsPageShell(title = stringRes("share_port"), layoutMode = layoutMode, onBack = onBack) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberKeptScroll())
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringRes("share_port_page_desc"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            current?.let {
                Text(
                    text = AppI18n.t("share_port_current", it),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.titleSmall
                )
            }
            val sharePortField = rememberKeptField("share-port", draft) { value ->
                    draft = value.filter(Char::isDigit).take(5)
                    status = null
                }
            OutlinedTextField(
                value = sharePortField.value,
                onValueChange = sharePortField::change,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).keepFocusAcrossLayouts("share-port"),
                singleLine = true,
                label = { Text(stringRes("share_port_field_label")) },
                supportingText = { Text(stringRes("share_port_range_hint")) },
                isError = status == SharePortResult.Invalid || status == SharePortResult.Busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Button(
                onClick = {
                    val port = requested ?: return@Button
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            SharePortControl.handler?.apply(port) ?: SharePortResult.Invalid
                        }
                        if (result is SharePortResult.Saved) {
                            current = result.port
                        }
                        status = result
                        busy = false
                    }
                },
                enabled = !busy && requested != null && requested != current,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) { Text(stringRes("share_port_save")) }
            val message = when (val result = status) {
                is SharePortResult.Saved -> AppI18n.t("share_port_saved", result.port)
                SharePortResult.Busy -> stringRes("share_port_busy")
                SharePortResult.Invalid -> stringRes("share_port_invalid")
                else -> null
            }
            if (message != null) {
                Text(
                    text = message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status is SharePortResult.Saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = stringRes("share_port_extension_hint"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
