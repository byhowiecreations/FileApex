package com.fileapex.friends.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.fileapex.friends.FriendsHub
import com.fileapex.friends.data.FriendLinkEntity
import com.fileapex.i18n.stringRes
import kotlinx.coroutines.launch
import com.fileapex.util.cancellableCatching

@Composable
internal fun FriendRenameDialog(friend: FriendLinkEntity, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember(friend.friendKey) { mutableStateOf(friend.label) }
    var failed by remember(friend.friendKey) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes("friends_rename")) },
        text = { Column { OutlinedTextField(text, { text = it.take(40); failed = false }, singleLine = true); if (failed) Text(stringRes("friends_rename_failed"), color = MaterialTheme.colorScheme.error) } },
        confirmButton = { Button(onClick = { scope.launch { com.fileapex.util.cancellableCatching("a Friends action") { FriendsHub.rename(friend.friendKey, text) }.onSuccess { onDismiss() }.onFailure { failed = true } } }) { Text(stringRes("save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes("cancel")) } }
    )
}

@Composable
internal fun FriendRemoveDialog(friend: FriendLinkEntity, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var failed by remember(friend.friendKey) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes("friends_remove") + " " + friend.label + "?") },
        text = { if (failed) Text(stringRes("friends_remove_failed"), color = MaterialTheme.colorScheme.error) },
        confirmButton = { Button(onClick = { scope.launch { com.fileapex.util.cancellableCatching("a Friends action") { FriendsHub.remove(friend.friendKey) }.onSuccess { onDismiss() }.onFailure { failed = true } } }) { Text(stringRes("friends_remove")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes("cancel")) } }
    )
}
