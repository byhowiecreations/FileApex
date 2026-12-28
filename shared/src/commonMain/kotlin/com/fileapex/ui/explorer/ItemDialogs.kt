package com.fileapex.ui.explorer

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.explorer.NameConflictPrompt
import com.fileapex.i18n.stringRes
import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptScope
import com.fileapex.util.sha256HexFileStreaming
import kotlinx.coroutines.launch
import kotlinx.io.IOException
import kotlinx.coroutines.CancellationException

@Composable
internal fun ItemChecksumDialog(item: RemoteFileItem, onClose: () -> Unit) {
    var bytesRead by rememberKept("checksum-read", item.id) { mutableLongStateOf(0L) }
    var hash by rememberKept("checksum", item.id) { mutableStateOf<String?>(null) }
    var failed by rememberKept("checksum-failed", item.id) { mutableStateOf(false) }
    val scope = rememberKeptScope()
    rememberKept("checksum-work", item.id) {
        scope.launch {
            try {
                hash = sha256HexFileStreaming(item.absolutePath) { bytesRead = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                failed = true
            }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.name, maxLines = 1) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(stringRes("checksum_sha256"), style = MaterialTheme.typography.labelMedium)
                val result = hash
                when {
                    failed -> Text(stringRes("checksum_failed"), color = MaterialTheme.colorScheme.error)
                    result != null -> SelectionContainer { Text(result, style = MaterialTheme.typography.bodyMedium) }
                    else -> {
                        Text(stringRes("checksum_calculating"), style = MaterialTheme.typography.bodyMedium)
                        val fraction = if (item.sizeBytes > 0L) (bytesRead.toFloat() / item.sizeBytes).coerceIn(0f, 1f) else 0f
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringRes(if (hash != null || failed) "close" else "cancel")) }
        }
    )
}

/** Name entry for Rename and New folder; the confirm button repeats the title unless [confirmKey] names another. */
@Composable
internal fun ItemNameDialog(
    titleKey: String,
    text: TextFieldValue,
    onTextChange: (TextFieldValue) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmKey: String = titleKey
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(titleKey)) },
        text = {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            // Wraps over several lines so a long name is fully visible and every part can be tapped.
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                singleLine = false,
                maxLines = 5,
                keyboardOptions = FileNameKeyboard,
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = text.text.isNotBlank()) { Text(stringRes(confirmKey)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes("cancel")) } }
    )
}

/** File names are not words: a keyboard that corrects them would change the name without being asked. */
internal val FileNameKeyboard = KeyboardOptions(autoCorrectEnabled = false)

/** Rename with the name selected up to its ending, so typing keeps the extension. */
@Composable
internal fun RenameItemDialog(item: RemoteFileItem, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by rememberKept("name", item.id) { mutableStateOf(TextFieldValue(item.name, TextRange(0, item.name.substringBeforeLast('.').length))) }
    ItemNameDialog(titleKey = "rename", text = name, onTextChange = { name = it }, onDismiss = onDismiss, onConfirm = { onRename(name.text) })
}

/** One clashing name at a time: Replace, Keep both or Skip, optionally for every clash left. Dismissing cancels the whole operation. */
@Composable
internal fun NameConflictDialog(prompt: NameConflictPrompt) {
    val ask by prompt.ask.collectAsState()
    val current = ask ?: return
    var applyToAll by remember(current) { mutableStateOf(false) }
    fun choose(choice: NameConflictChoice) = prompt.answer(choice, applyToAll)
    AlertDialog(
        onDismissRequest = prompt::cancel,
        title = { Text(stringRes("name_conflict_title", current.name)) },
        text = {
            Column {
                Text(stringRes("name_conflict_body"))
                if (current.remaining > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Checkbox(checked = applyToAll, onCheckedChange = { applyToAll = it })
                        Text(stringRes("apply_to_all_remaining", current.remaining))
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { choose(NameConflictChoice.Skip) }) { Text(stringRes("skip_action")) }
                TextButton(onClick = { choose(NameConflictChoice.KeepBoth) }) { Text(stringRes("keep_both")) }
                TextButton(onClick = { choose(NameConflictChoice.Replace) }) { Text(stringRes("replace_action")) }
            }
        }
    )
}
