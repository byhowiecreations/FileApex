package com.fileapex.watch

import android.content.ComponentName
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ResourceBuilders.Resources
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders.ResourcesRequest
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import com.fileapex.wear.link.WatchUnread
import com.fileapex.wear.link.WearLink
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Unread posts and a button for a new note. The system asks for it only when the tile is looked at or has grown old. */
class BoardTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onTileRequest(request: TileRequest): ListenableFuture<Tile> = answer("tile") {
        val unread = withTimeoutOrNull(TILE_TIMEOUT_MS) {
            WearLink.decode(WatchUnread.serializer(), PairedPhone(this@BoardTileService).ask(WearLink.UNREAD, ByteArray(0)))
        }?.count
        val layout = materialScope(this, request.deviceConfiguration) { board(unread) }
        Tile.Builder()
            .setResourcesVersion(RESOURCES)
            .setFreshnessIntervalMillis(FRESH_FOR_MS)
            .setTileTimeline(Timeline.fromLayoutElement(layout))
            .build()
    }

    override fun onTileResourcesRequest(request: ResourcesRequest): ListenableFuture<Resources> =
        answer("resources") { Resources.Builder().setVersion(RESOURCES).build() }

    private fun MaterialScope.board(unread: Int?): LayoutElement = primaryLayout(
        titleSlot = { text(getString(R.string.board).layoutString) },
        mainSlot = {
            val line = when (unread) {
                null -> getString(R.string.phone_away)
                0 -> getString(R.string.unread_none)
                else -> getString(R.string.unread_count, unread)
            }
            text(line.layoutString, typography = if (unread == null) Typography.BODY_SMALL else Typography.TITLE_LARGE, maxLines = 4)
        },
        bottomSlot = { textEdgeButton(onClick = clickable(open(newNote = true))) { text(getString(R.string.new_note).layoutString) } },
        onClick = clickable(open(newNote = false))
    )

    private fun open(newNote: Boolean) = ActionBuilders.launchAction(
        ComponentName(this, MainActivity::class.java),
        mapOf(
            MainActivity.EXTRA_NEW_NOTE to ActionBuilders.booleanExtra(newNote),
            MainActivity.EXTRA_FROM_SHORTCUT to ActionBuilders.booleanExtra(newNote)
        )
    )

    private fun <T> answer(name: String, work: suspend () -> T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { done ->
        val job = scope.launch {
            try {
                done.set(work())
            } finally {
                done.setCancelled()
            }
        }
        done.addCancellationListener({ job.cancel() }, Runnable::run)
        name
    }

    private companion object {
        const val RESOURCES = "1"
        const val FRESH_FOR_MS = 15 * 60 * 1000L
        /** The system gives up on a tile after ten seconds. */
        const val TILE_TIMEOUT_MS = 7_000L
    }
}
