package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.domain.transfer.FolderDifference
import com.fileapex.domain.transfer.FolderMatch
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.explorer.FolderCompareSession
import com.fileapex.presentation.explorer.FolderCompareWork
import com.fileapex.presentation.explorer.FolderSide
import com.fileapex.ui.formatBytes
import com.fileapex.ui.rememberKept
import kotlinx.coroutines.CoroutineScope

/** Split view's Compare: opens the comparison of the two folders shown. [copyScope] outlives the dialog, so a copy goes on. */
@Composable
internal fun CompareFoldersButton(folders: Pair<FolderSide, FolderSide>, copyScope: CoroutineScope) {
    val (first, second) = folders
    val shown = rememberKept("compare") { OpenCompare() }
    val comparable = first.path.isNotBlank() && second.path.isNotBlank() && first.target !is BrowseTarget.Demo && second.target !is BrowseTarget.Demo &&
        !(first.target.deviceId == second.target.deviceId && first.path == second.path)
    TextButton(
        onClick = { shown.session = FolderCompareSession(first, second, copyScope).also { it.refresh() } },
        enabled = comparable
    ) { Text(stringRes("compare_action"), maxLines = 1) }
    shown.session?.let { session -> FolderCompareDialog(session, onClose = shown::close) }
}

/** The open comparison; it goes on through a layout change and stops when it or the page is closed. */
private class OpenCompare : AutoCloseable {
    var session by mutableStateOf<FolderCompareSession?>(null)

    override fun close() {
        session?.close()
        session = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderCompareDialog(session: FolderCompareSession, onClose: () -> Unit) {
    val state by session.state.collectAsState()
    var shown by remember { mutableStateOf<FolderMatch?>(null) }
    val groups = FolderMatch.entries.associateWith { match -> state.rows.filter { it.match == match } }.filterValues { it.isNotEmpty() }
    val current = shown?.takeIf { it in groups } ?: groups.keys.firstOrNull()
    val idle = state.work == null
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringRes("compare_title")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("A: ${sideLabel(session.first)}", style = MaterialTheme.typography.bodyMedium)
                Text("B: ${sideLabel(session.second)}", style = MaterialTheme.typography.bodyMedium)
                state.work?.let { WorkRow(it) }
                state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
                if (idle && state.listed && state.rows.isEmpty()) Text(stringRes("compare_both_empty"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.forEach { (match, rows) ->
                        FilterChip(selected = match == current, onClick = { shown = match }, label = { Text("${stringRes(labelKey(match))} (${rows.size})") })
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
                    items(groups[current].orEmpty(), key = { it.path }) { DifferenceRow(it) }
                }
                if (idle) {
                    val toSecond = groups[FolderMatch.OnlyFirst]?.size ?: 0
                    val toFirst = groups[FolderMatch.OnlySecond]?.size ?: 0
                    val sameSize = groups[FolderMatch.SameSize]?.size ?: 0
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (toSecond > 0) OutlinedButton(onClick = { session.copyMissing(toSecond = true, toFirst = false) }) { Text(stringRes("compare_copy_to_second", toSecond)) }
                        if (toFirst > 0) OutlinedButton(onClick = { session.copyMissing(toSecond = false, toFirst = true) }) { Text(stringRes("compare_copy_to_first", toFirst)) }
                        if (toSecond > 0 && toFirst > 0) OutlinedButton(onClick = { session.copyMissing(toSecond = true, toFirst = true) }) { Text(stringRes("compare_copy_both")) }
                        if (sameSize > 0) OutlinedButton(onClick = session::checkContents) { Text(stringRes("compare_check", sameSize)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringRes("close")) } },
        dismissButton = { if (idle) TextButton(onClick = session::refresh) { Text(stringRes("refresh")) } }
    )
}

@Composable
private fun sideLabel(side: FolderSide): String =
    "${if (side.target is BrowseTarget.Local) stringRes("pane_local") else side.target.displayName}, ${side.folderName}"

@Composable
private fun WorkRow(work: FolderCompareWork) {
    val modifier = Modifier.fillMaxWidth()
    when (work) {
        FolderCompareWork.Listing -> { Text(stringRes("compare_listing")); LinearProgressIndicator(modifier) }
        FolderCompareWork.Copying -> { Text(stringRes("compare_copying")); LinearProgressIndicator(modifier) }
        is FolderCompareWork.Checking -> {
            Text(stringRes("compare_checking", work.done, work.total))
            LinearProgressIndicator(progress = { work.done.toFloat() / work.total }, modifier = modifier)
        }
    }
}

@Composable
private fun DifferenceRow(row: FolderDifference) {
    val sizes = listOfNotNull(row.first, row.second).map { if (it.isDirectory) AppI18n.t("compare_folder") else formatBytes(it.sizeBytes) }.distinct()
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(row.path, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(sizes.joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun labelKey(match: FolderMatch): String = when (match) {
    FolderMatch.OnlyFirst -> "compare_only_first"
    FolderMatch.OnlySecond -> "compare_only_second"
    FolderMatch.Different -> "compare_different"
    FolderMatch.SameSize -> "compare_same_size"
    FolderMatch.Same -> "compare_same"
    FolderMatch.Unreadable -> "compare_unreadable"
}
