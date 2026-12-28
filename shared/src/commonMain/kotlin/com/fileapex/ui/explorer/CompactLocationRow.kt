package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.domain.browse.BrowsePlace
import com.fileapex.domain.browse.LocationView
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.BrowseTarget
import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptField

internal val LocalCompactStackedSplit = compositionLocalOf { false }

@Composable
internal fun CompactLocationRow(
    target: BrowseTarget,
    view: LocationView,
    path: String,
    loadPlaces: suspend () -> List<BrowsePlace>,
    browseRoot: String,
    onJump: (String) -> Unit,
    frame: ExplorerFrame,
    compactSplit: Boolean
) {
    if (!compactSplit) {
        ExplorerLocationMenu(
            target = target,
            view = view,
            path = path,
            loadPlaces = loadPlaces,
            browseRoot = browseRoot,
            onJump = onJump,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (view == LocationView.SplitView) 12.dp else 16.dp, vertical = 4.dp)
        )
        return
    }
    var filterOpen by rememberKept("filter-open") { mutableStateOf(false) }
    var draft by rememberKept("filter-draft") { mutableStateOf(frame.filterQuery) }
    val hasFilter = frame.filterQuery.isNotBlank()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExplorerLocationMenu(
            target = target,
            view = view,
            path = path,
            loadPlaces = loadPlaces,
            browseRoot = browseRoot,
            onJump = onJump,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(2.dp))
        IconButton(
            onClick = {
                draft = frame.filterQuery
                filterOpen = true
            },
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = stringRes("filter"),
                tint = if (hasFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
    if (filterOpen) {
        AlertDialog(
            onDismissRequest = { filterOpen = false },
            title = { Text(stringRes("filter")) },
            text = {
                val filterWordsField = rememberKeptField("filter-words", draft) { draft = it }
                OutlinedTextField(
                    value = filterWordsField.value,
                    onValueChange = filterWordsField::change,
                    singleLine = true,
                    placeholder = { Text(stringRes("filter")) },
                    supportingText = { Text(stringRes("filter_words_tip")) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    frame.filterQuery = draft
                    filterOpen = false
                }) {
                    Text(stringRes("filter"))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (hasFilter || draft.isNotBlank()) {
                        draft = ""
                        frame.filterQuery = ""
                    }
                    filterOpen = false
                }) {
                    Text(stringRes(if (hasFilter) "clear" else "cancel"))
                }
            }
        )
    }
}
