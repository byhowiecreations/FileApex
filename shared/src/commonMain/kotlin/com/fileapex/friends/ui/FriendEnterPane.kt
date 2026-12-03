package com.fileapex.friends.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.friends.FriendsHub
import com.fileapex.i18n.stringRes
import com.fileapex.platform.isDesktopHost
import kotlinx.coroutines.launch

@Composable
internal fun FriendEnterPane(prefill: String, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val input = remember(prefill) { FriendInviteForm(prefill) }
    var scanning by remember { mutableStateOf(false) }
    var scanGeneration by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf<String?>(null) }
    val genericError = stringRes("friends_error_generic")
    val invalidInvite = stringRes("friends_scan_invalid")
    if (!isDesktopHost()) {
        if (!scanning) OutlinedButton(onClick = { scanning = true }, enabled = !busy) { Text(stringRes("friends_scan_invite")) }
        else {
            key(scanGeneration) {
                com.fileapex.ui.PairingQrScanner(onQrText = { text ->
                    if (input.acceptScan(text)) { scanning = false; error = null } else error = invalidInvite
                }, modifier = Modifier.fillMaxWidth().height(220.dp), enabled = !busy)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { scanGeneration++; error = null }) { Text(stringRes("friends_scan_again")) }
                TextButton(onClick = { scanning = false }) { Text(stringRes("cancel")) }
            }
        }
    }
    OutlinedTextField(input.link, { input.link = it }, label = { Text(stringRes("friends_paste_invite")) }, isError = input.link.isNotBlank() && !input.inviteValid, maxLines = 2, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(
        input.pin,
        input::pinChanged,
        label = { Text(stringRes("friends_pin")) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(input.name, { input.name = it.take(40) }, label = { Text(stringRes("friends_your_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    added?.let { Text(stringRes("friends_added", it), color = MaterialTheme.colorScheme.primary) }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy && input.canJoin, onClick = {
            busy = true; error = null
            scope.launch {
                FriendsHub.join(input.link, input.pin, input.name.trim())
                    .onSuccess { added = it; FriendsUi.incomingInvite.value = null; onDone() }
                    .onFailure { error = it.message ?: genericError }
                busy = false
            }
        }) { Text(stringRes(if (busy) "friends_joining" else "friends_join")) }
        OutlinedButton(onClick = onDone) { Text(stringRes("close")) }
    }
}
