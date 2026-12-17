package com.fileapex.friends.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fileapex.di.FileApexServices
import com.fileapex.friends.FriendPaths
import com.fileapex.friends.FriendsHub
import com.fileapex.friends.data.FriendLinkEntity
import com.fileapex.i18n.stringRes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private typealias PanelMode = FriendsUi.Mode

/** The Friends window content: one of the list, invite or enter-invite steps, and the dialogs the list opens. */
@Composable
internal fun FriendsPanel(onClose: () -> Unit) {
    val friends by FriendsHub.friends.collectAsState()
    val incomingText by FriendsUi.incomingInvite.collectAsState()
    val mode by FriendsUi.mode.collectAsState()
    fun setMode(m: PanelMode) { FriendsUi.mode.value = m }
    LaunchedEffect(incomingText) { if (incomingText != null) setMode(PanelMode.Enter) }
    LaunchedEffect(Unit) { FriendsHub.joined.collect { setMode(PanelMode.List) } }
    LaunchedEffect(Unit) { FriendsHub.added.collect { setMode(PanelMode.List) } }
    FriendPathRefreshEffect(friends.map { it.friendKey }, active = mode == PanelMode.List)
    var sendTo by remember { mutableStateOf<FriendLinkEntity?>(null) }
    var renameOf by remember { mutableStateOf<FriendLinkEntity?>(null) }
    var removeOf by remember { mutableStateOf<FriendLinkEntity?>(null) }
    val pick = rememberFriendFilePicker { picked ->
        val target = sendTo
        sendTo = null
        if (picked.isNotEmpty() && target != null) FriendsHub.queueFiles(target.friendKey, picked)
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringRes(when (mode) { PanelMode.Invite -> "friends_invite"; PanelMode.Enter -> "friends_enter"; PanelMode.List -> "groups_title" }), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            FriendQueueButton()
        }
        if (!FriendsHub.available) {
            Text(stringRes("friends_unavailable"), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onClose) { Text(stringRes("close")) }
            return@Column
        }
        when (mode) {
            PanelMode.Invite -> FriendInvitePane(onBack = { setMode(PanelMode.List) })
            PanelMode.Enter -> FriendEnterPane(prefill = incomingText.orEmpty(), onDone = { FriendsUi.incomingInvite.value = null; setMode(PanelMode.List) })
            PanelMode.List -> FriendsListPane(
                onInvite = { setMode(PanelMode.Invite) },
                onEnter = { setMode(PanelMode.Enter) },
                onSend = { friend -> sendTo = friend; pick() },
                onRename = { renameOf = it },
                onRemove = { removeOf = it },
                onClose = onClose
            )
        }
    }

    renameOf?.let { FriendRenameDialog(it, onDismiss = { renameOf = null }) }
    removeOf?.let { FriendRemoveDialog(it, onDismiss = { removeOf = null }) }
}

/** Path details are only worth fetching while the list is on screen. */
@Composable
private fun FriendPathRefreshEffect(friendKeys: List<String>, active: Boolean) {
    LaunchedEffect(friendKeys, active) {
        if (active) while (true) { FriendPaths.tracker.refresh(friendKeys); delay(3_000L) }
    }
}

@Composable
private fun FriendsListPane(
    onInvite: () -> Unit,
    onEnter: () -> Unit,
    onSend: (FriendLinkEntity) -> Unit,
    onRename: (FriendLinkEntity) -> Unit,
    onRemove: (FriendLinkEntity) -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val friends by FriendsHub.friends.collectAsState()
    val transfers by FriendsHub.transfers.collectAsState()
    val pinned by FriendsHub.pinned.collectAsState()
    val paths by FriendPaths.tracker.paths.collectAsState()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(onClick = onInvite, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.weight(1f)) {
            Text(stringRes("friends_invite"), maxLines = 1, textAlign = TextAlign.Center)
        }
        OutlinedButton(onClick = onEnter, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.weight(1f)) {
            Text(stringRes("friends_enter"), maxLines = 1, textAlign = TextAlign.Center)
        }
    }
    FriendsHideIpRow()
    HorizontalDivider()
    if (friends.isEmpty()) Text(stringRes("friends_none"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    friends.groupBy { it.groupName }.forEach { (group, members) ->
        Text(group, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        members.forEach { friend ->
            FriendCard(
                friend = friend,
                transfers = transfers.filter { it.friendKey == friend.friendKey },
                pinned = friend.friendKey in pinned,
                onSend = { onSend(friend) },
                onRename = { onRename(friend) },
                onRemove = { onRemove(friend) },
                onAutoAccept = { on -> scope.launch { FriendsHub.setAutoAccept(friend.friendKey, on) } },
                onPin = { on -> FriendsHub.setPinned(friend.friendKey, on) },
                onFilesDropped = { files -> FriendsHub.queueFiles(friend.friendKey, files) },
                path = paths[friend.friendKey],
                onDroppedOnHome = { FriendsHub.setPinned(friend.friendKey, true); FriendsUi.stage.value = FriendsUi.Stage.Closed },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { FriendsUi.stage.value = FriendsUi.Stage.Intro }) { Text(stringRes("friends_intro_title")) }
        TextButton(onClick = onClose) { Text(stringRes("close")) }
    }
}

@Composable
private fun FriendsHideIpRow() {
    var hideIp by remember { mutableStateOf(FileApexServices.settings.friends.hideIp()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringRes("friends_hide_ip"), fontWeight = FontWeight.Medium)
            Text(stringRes("friends_hide_ip_warning"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = hideIp, onCheckedChange = {
            hideIp = it
            FileApexServices.settings.friends.setHideIp(it)
            FriendsHub.hideIpChanged()
        })
    }
}
