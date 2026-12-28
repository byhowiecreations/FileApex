package com.fileapex.watch

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import com.fileapex.wear.link.WatchPost

private val fileApexColors = ColorScheme(
    primary = Color(0xFF5EEAD4),
    primaryDim = Color(0xFF2DD4BF),
    primaryContainer = Color(0xFF0F766E),
    onPrimary = Color(0xFF00201D),
    onPrimaryContainer = Color(0xFFE6F4F3)
)

private const val BOARD = "board"
private const val DEVICES = "devices"

/** Screens are named by what they show: the board, the devices, or the id of one post. */
@Composable
fun WatchApp(watch: WatchViewModel, onNewNote: () -> Unit) {
    val state by watch.model.state.collectAsState()
    var screen by rememberSaveable { mutableStateOf(BOARD) }
    BackHandler(enabled = screen != BOARD) { screen = BOARD }
    MaterialTheme(colorScheme = fileApexColors) {
        AppScaffold {
            SwipeToDismissBox(
                onDismissed = { screen = BOARD },
                userSwipeEnabled = screen != BOARD,
                backgroundKey = BOARD,
                contentKey = screen
            ) { isBackground ->
                val shown = if (isBackground) BOARD else screen
                val post = state.board?.posts?.firstOrNull { it.id == shown }
                when {
                    shown == DEVICES -> DevicesScreen(state, watch)
                    post != null -> PostScreen(post, watch)
                    else -> BoardScreen(state, watch, onNewNote) { screen = it }
                }
            }
        }
    }
}

@Composable
private fun BoardScreen(state: WatchBoardState, watch: WatchViewModel, onNewNote: () -> Unit, open: (String) -> Unit) {
    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(
        scrollState = list,
        edgeButton = { EdgeButton(onClick = onNewNote) { Text(stringResource(R.string.new_note)) } }
    ) { padding ->
        TransformingLazyColumn(state = list, contentPadding = padding) {
            title { stringResource(R.string.board) }
            state.unsent?.let { note ->
                item(key = "unsent") {
                    Button(onClick = { watch.retry() }, modifier = Modifier.fillMaxWidth(), secondaryLabel = { Text(stringResource(R.string.send_again)) }) {
                        Text(stringResource(R.string.not_sent, note.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val board = state.board
            if (state.phoneAway) {
                item(key = "away") {
                    FilledTonalButton(onClick = { watch.refresh() }, modifier = Modifier.fillMaxWidth(), secondaryLabel = { Text(stringResource(R.string.try_again)) }) {
                        Text(stringResource(R.string.phone_away))
                    }
                }
            } else if (board == null) {
                item(key = "loading") { CircularProgressIndicator() }
            } else if (board.posts.isEmpty()) {
                item(key = "empty") { Text(stringResource(R.string.no_posts), textAlign = TextAlign.Center) }
            }
            items(board?.posts.orEmpty(), key = { it.id }) { PostCard(it) { open(it.id) } }
            if (board != null) {
                item(key = "ring") {
                    OutlinedButton(onClick = { open(DEVICES) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ring_device)) }
                }
            }
        }
    }
}

@Composable
private fun PostCard(post: WatchPost, onClick: () -> Unit) {
    val unread = stringResource(R.string.unread)
    TitleCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { if (post.unread) contentDescription = unread },
        title = { Text(post.author, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (post.unread) MaterialTheme.colorScheme.primary else Color.Unspecified) },
        time = { Text(ago(post.epochMs)) }
    ) {
        Text(post.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
        post.checklist?.let { lines -> Text(stringResource(R.string.list_progress, lines.count { it.done }, lines.size)) }
    }
}

@Composable
private fun PostScreen(post: WatchPost, watch: WatchViewModel) {
    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = list) { padding ->
        TransformingLazyColumn(state = list, contentPadding = padding) {
            title { post.author }
            item(key = "text") { Text(post.text, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) }
            items(post.checklist.orEmpty(), key = { it.id }) { line ->
                CheckboxButton(
                    checked = line.done,
                    onCheckedChange = { watch.check(post.id, line.id, it) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(line.text, maxLines = Int.MAX_VALUE) }
            }
            item(key = "time") { Text(ago(post.epochMs), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun DevicesScreen(state: WatchBoardState, watch: WatchViewModel) {
    val list = rememberTransformingLazyColumnState()
    val devices = state.board?.devices.orEmpty()
    ScreenScaffold(scrollState = list) { padding ->
        TransformingLazyColumn(state = list, contentPadding = padding) {
            title { stringResource(R.string.ring_device) }
            if (devices.isEmpty()) item(key = "none") { Text(stringResource(R.string.no_devices), textAlign = TextAlign.Center) }
            items(devices, key = { it.id }) { device ->
                FilledTonalButton(
                    onClick = { watch.ring(device) },
                    modifier = Modifier.fillMaxWidth(),
                    secondaryLabel = if (device.online) null else ({ Text(stringResource(R.string.offline)) })
                ) { Text(device.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            item(key = "end") { Spacer(Modifier.height(8.dp)) }
        }
    }
}

private fun TransformingLazyColumnScope.title(text: @Composable () -> String) = item(key = "title") {
    ListHeader { Text(text(), modifier = Modifier.semantics { heading() }) }
}

private fun ago(epochMs: Long): String =
    DateUtils.getRelativeTimeSpanString(epochMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
