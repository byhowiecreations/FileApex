package com.fileapex.friends.transfer

import com.fileapex.io.*
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.util.TimeUtils
import kotlinx.io.IOException
import com.fileapex.util.addExactOrNull
import com.fileapex.util.randomUuidString
import com.fileapex.iroh.IrohStream
import com.fileapex.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FriendTransferDirection { SEND, RECEIVE }

enum class FriendTransferStatus {
    QUEUED, PREPARING, CONNECTING, WAITING, ACTIVE, VERIFYING, DONE, REFUSED, FAILED, CANCELED;

    val finished: Boolean get() = this == DONE || this == REFUSED || this == FAILED || this == CANCELED
}

/** One file moving to or from a friend. [speedBps] is averaged over the active part of the transfer. */
data class FriendTransfer(
    val id: String,
    val friendKey: String,
    val friendLabel: String,
    val direction: FriendTransferDirection,
    val fileName: String,
    val totalBytes: Long,
    val doneBytes: Long = 0L,
    val status: FriendTransferStatus = FriendTransferStatus.QUEUED,
    val speedBps: Long = 0L,
    /** Why a file was refused without asking: `size` or `space`. */
    val note: String = "",
    /** The file a send reads, null for a receive. */
    val sourcePath: String? = null
) {
    val fraction: Float get() = if (totalBytes <= 0L) 0f else (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

/** The files that sends to friends still read. */
fun filesBeingSent(transfers: List<FriendTransfer>): Set<String> =
    transfers.filterNot { it.status.finished }.mapNotNullTo(mutableSetOf()) { it.sourcePath }

/**
 * The transfers the Groups window and the notification show. Progress updates are cut to one per [minGapMs] per
 * transfer so a fast link does not recompose the screen for every chunk; a status change always goes through.
 */
class FriendsTransferBoard(
    private val scope: CoroutineScope,
    private val now: () -> Long = { TimeUtils.now() },
    private val minGapMs: Long = 150L,
    private val keepFinishedMs: Long = 60_000L,
    private val onChange: (FriendTransfer) -> Unit = {}
) {
    private val monitor = Lock()
    private val internal = MutableStateFlow<List<FriendTransfer>>(emptyList())
    val transfers: StateFlow<List<FriendTransfer>> = internal.asStateFlow()
    private val lastEmit = ConcurrentHashMap<String, Long>()
    private val activeSince = ConcurrentHashMap<String, Pair<Long, Long>>()

    fun get(id: String): FriendTransfer? = monitor.withLock { internal.value.firstOrNull { it.id == id } }

    fun put(transfer: FriendTransfer) {
        monitor.withLock {
            internal.update { list -> if (list.any { it.id == transfer.id }) list.map { if (it.id == transfer.id) transfer else it } else list + transfer }
            lastEmit[transfer.id] = now()
            onChange(transfer)
        }
    }

    fun status(id: String, status: FriendTransferStatus, note: String = "") {
        monitor.withLock {
            val current = get(id) ?: return
            if (current.status.finished || current.status == status) return
            if (status == FriendTransferStatus.ACTIVE) activeSince[id] = now() to current.doneBytes
            val updated = current.copy(status = status, note = note.ifEmpty { current.note }, doneBytes = if (status == FriendTransferStatus.DONE) current.totalBytes else current.doneBytes)
            put(updated)
            if (status.finished) {
                activeSince.remove(id)
                scope.launch { delay(keepFinishedMs); drop(id) }
            }
        }
    }

    fun progress(id: String, done: Long) {
        monitor.withLock {
            val current = get(id) ?: return
            if (current.status.finished) return
            val t = now()
            if (t - (lastEmit[id] ?: 0L) < minGapMs) return
            val (since, fromBytes) = activeSince[id] ?: (t to done)
            val elapsed = t - since
            val speed = if (elapsed > 0) (done - fromBytes) * 1000 / elapsed else 0L
            put(current.copy(doneBytes = done, speedBps = speed.coerceAtLeast(0L)))
        }
    }

    fun drop(id: String) {
        monitor.withLock {
            internal.update { list -> list.filterNot { it.id == id } }
            lastEmit.remove(id)
            activeSince.remove(id)
        }
    }
}

/** Files waiting to be sent, first in first out within each friend's lane limits. */
class FriendsSendQueue {
    private val monitor = Lock()
    /**
     * [owned] marks a private copy the queue made for a share; it is deleted when the transfer ends or is dropped.
     * [sizeBytes] is kept because the file may not be there before its turn or after it.
     */
    data class Item(val id: String, val friendKey: String, val file: File, val owned: Boolean = false, val batch: FriendSendBatch? = null, val sizeBytes: Long = file.length())

    private val items = ArrayDeque<Item>()

    fun add(item: Item) { monitor.withLock { items.addLast(item) } }

    fun enqueue(friendKey: String, label: String, files: List<File>, owned: (File) -> Boolean, board: FriendsTransferBoard, scope: CoroutineScope, sizeOf: (File) -> Long = { it.length() }, openBatch: suspend () -> IrohStream) {
        monitor.withLock {
            val prepared = files.chunked(FriendsBatchWire.MAX_FILES).flatMap { chunk ->
                val measured = chunk.map { it to sizeOf(it) }
                val total = measured.fold(0L) { sum, (_, size) -> addExactOrNull(sum, size) ?: throw IOException("Selected files exceed the supported batch size") }
                val batch = if (chunk.size > 1) FriendSendBatch(
                    FriendBatch(randomUuidString().replace("-", ""), chunk.size, total, chunk.take(FriendsBatchWire.MAX_NAMES).map { it.name }), scope, openBatch
                ) else null
                measured.map { (file, size) -> Item("s${randomUuidString()}", friendKey, file, owned(file), batch, size) }
            }
            prepared.forEach { item ->
                board.put(FriendTransfer(item.id, friendKey, label, FriendTransferDirection.SEND, item.file.name, item.sizeBytes, status = FriendTransferStatus.QUEUED, sourcePath = item.file.path))
                items.addLast(item)
            }
        }
    }

    fun take(friendKey: String, skipLarge: Boolean = false, largeBytes: Long = Long.MAX_VALUE): Item? {
        monitor.withLock {
            val at = items.indexOfFirst { it.friendKey == friendKey && !(skipLarge && it.sizeBytes >= largeBytes) }
            return if (at < 0) null else items.removeAt(at)
        }
    }

    /** The item when it was still waiting and is now gone. */
    fun removeItem(id: String): Item? {
        monitor.withLock {
            val at = items.indexOfFirst { it.id == id }
            return if (at < 0) null else items.removeAt(at).also { it.batch?.release() }
        }
    }

    /** True when the item was still waiting and is now gone. */
    fun remove(id: String): Boolean = monitor.withLock { removeItem(id) != null }

    fun idsFor(friendKey: String): List<String> = monitor.withLock { items.filter { it.friendKey == friendKey }.map { it.id } }
}
