package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.fileapex.data.files.RenamePlan
import com.fileapex.data.files.RenamePreview
import com.fileapex.data.files.RenameProblem
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptField
import com.fileapex.util.TimeUtils

/** New names for a selection, every one shown before anything is renamed. A clash or a bad name keeps Rename off. */
@Composable
internal fun BulkRenameDialog(
    items: List<RemoteFileItem>,
    taken: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<Pair<RemoteFileItem, String>>) -> Unit
) {
    var find by rememberKept("find") { mutableStateOf("") }
    var replacementField by rememberKept("replacement") { mutableStateOf(TextFieldValue()) }
    val replacement = replacementField.text
    fun insert(part: String, focus: FocusManager) {
        val at = replacementField.selection
        replacementField = TextFieldValue(replacement.replaceRange(at.min, at.max, part), TextRange(at.min + part.length))
        // The keyboard covers the preview and the buttons; after this the name is usually complete.
        focus.clearFocus()
    }
    val plan = remember(items, taken, find, replacement) { RenamePlan.preview(items, find, replacement, taken, TimeUtils::localDay) }
    val changed = plan.filter { it.changed }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes("bulk_rename_title", AppI18n.plural("items_count", items.size))) },
        text = {
            // Read in here: a dialog is a window with its own focus.
            val focus = LocalFocusManager.current
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val findField = rememberKeptField("find", find) { find = it }
                OutlinedTextField(
                    value = findField.value,
                    onValueChange = findField::change,
                    label = { Text(stringRes("bulk_rename_find")) },
                    supportingText = { Text(stringRes("bulk_rename_find_hint")) },
                    singleLine = true,
                    keyboardOptions = FileNameKeyboard,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = replacementField,
                    onValueChange = { replacementField = it },
                    label = { Text(stringRes("bulk_rename_new")) },
                    singleLine = true,
                    keyboardOptions = FileNameKeyboard,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { insert(RenamePlan.COUNTER, focus) }, label = { Text(stringRes("bulk_rename_number")) })
                    AssistChip(onClick = { insert(RenamePlan.DATE, focus) }, label = { Text(stringRes("bulk_rename_date")) })
                }
                HorizontalDivider()
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                    items(plan, key = { it.item.id }) { RenamePreviewRow(it) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(changed.map { it.item to it.newName }) },
                enabled = changed.isNotEmpty() && changed.none { it.problem != null }
            ) { Text(stringRes("rename")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes("cancel")) } }
    )
}

@Composable
private fun RenamePreviewRow(row: RenamePreview) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(row.item.name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (row.changed) {
            Text(row.newName, style = MaterialTheme.typography.bodyMedium, color = if (row.problem == null) colors.onSurface else colors.error)
        }
        row.problem?.let { problem ->
            Text(
                stringRes(if (problem == RenameProblem.Taken) "bulk_rename_taken" else "bulk_rename_invalid"),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error
            )
        }
    }
}
