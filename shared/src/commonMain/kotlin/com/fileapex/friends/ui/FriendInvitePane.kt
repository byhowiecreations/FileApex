package com.fileapex.friends.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.friends.ActiveInvite
import com.fileapex.friends.FriendsHub
import com.fileapex.i18n.stringRes
import com.fileapex.platform.PlatformClipboard
import com.fileapex.platform.isDesktopHost
import io.github.alexzhirkevich.qrose.options.QrErrorCorrectionLevel
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import kotlinx.coroutines.launch
import com.fileapex.util.cancellableCatching

@Composable
internal fun FriendInvitePane(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val groups = listOf("friends_group_friends", "friends_group_family", "friends_group_coworkers", "friends_group_other")
    var groupKey by remember { mutableStateOf(groups[0]) }
    var custom by remember { mutableStateOf("") }
    var myName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val invite by FriendsHub.activeInvite.collectAsState()
    val genericError = stringRes("friends_error_generic")
    val groupLabel = stringRes(groupKey)

    val active: ActiveInvite? = invite
    if (active == null) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            groups.forEach { k -> FilterChip(
                selected = groupKey == k, onClick = { groupKey = k }, label = { Text(stringRes(k)) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary)
            ) }
        }
        if (groupKey == "friends_group_other") OutlinedTextField(custom, { custom = it.take(40) }, label = { Text(stringRes("friends_group_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(myName, { myName = it.take(40) }, label = { Text(stringRes("friends_your_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && myName.isNotBlank(), onClick = {
                busy = true; error = null
                val group = if (groupKey == "friends_group_other") custom.ifBlank { groupLabel } else groupLabel
                scope.launch {
                    cancellableCatching("a Friends action") { FriendsHub.createInvite(group, myName.trim()) }.onFailure { error = it.message ?: genericError }
                    busy = false
                }
            }) { Text(stringRes("friends_create_invite")) }
            OutlinedButton(onClick = onBack) { Text(stringRes("cancel")) }
        }
    } else {
        val painter = rememberQrCodePainter(active.uri) { errorCorrectionLevel = QrErrorCorrectionLevel.Low }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(12.dp)) {
                Image(painter, contentDescription = null, modifier = Modifier.size(220.dp))
            }
            Text(stringRes("friends_pin_help"), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            Text(active.pin.chunked(3).joinToString(" "), fontSize = 40.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Text(stringRes("friends_invite_expires"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val message = stringRes("friends_invite_message", active.uri)
            var copied by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                if (!isDesktopHost()) Button(onClick = { PlatformClipboard.sharePlainText(message, "FileApex") }) { Text(stringRes("friends_share_link")) }
                // The desktop share would open a web page and a messenger may wrap a custom link as a .url file: copy plain text instead.
                if (isDesktopHost()) Button(onClick = { PlatformClipboard.setSystemClipboardText(message); copied = true }) { Text(stringRes("friends_copy_message")) }
                OutlinedButton(onClick = { PlatformClipboard.setSystemClipboardText(active.uri); copied = true }) { Text(stringRes("friends_copy_link")) }
            }
            if (copied) Text(stringRes("friends_link_copied"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TextButton(enabled = !busy, onClick = {
                busy = true; error = null
                scope.launch {
                    com.fileapex.util.cancellableCatching("a Friends action") { FriendsHub.cancelInvite(); onBack() }
                        .onFailure { error = genericError }
                    busy = false
                }
            }) { Text(stringRes("close")) }
        }
    }
}
