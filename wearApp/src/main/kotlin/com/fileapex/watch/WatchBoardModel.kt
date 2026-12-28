package com.fileapex.watch

import com.fileapex.wear.link.WatchAnswer
import com.fileapex.wear.link.WatchBoard
import com.fileapex.wear.link.WatchCheck
import com.fileapex.wear.link.WatchNote
import com.fileapex.wear.link.WatchRing
import com.fileapex.wear.link.WearLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Asks the phone; null when it is out of reach or did not understand. */
fun interface Phone {
    suspend fun ask(path: String, body: ByteArray): ByteArray?
}

data class WatchBoardState(
    val board: WatchBoard? = null,
    val loading: Boolean = false,
    val phoneAway: Boolean = false,
    /** A note that did not get through. Kept while the app is open, so spoken words are not lost. */
    val unsent: WatchNote? = null
)

class WatchBoardModel(private val phone: Phone, private val newId: () -> String, private val watchName: () -> String) {
    private val current = MutableStateFlow(WatchBoardState())
    val state: StateFlow<WatchBoardState> = current.asStateFlow()

    suspend fun refresh() {
        current.update { it.copy(loading = true) }
        var board: WatchBoard? = null
        try {
            board = WearLink.decode(WatchBoard.serializer(), phone.ask(WearLink.BOARD, NOTHING))
        } finally {
            current.update { it.copy(board = board ?: it.board, loading = false, phoneAway = board == null) }
        }
    }

    suspend fun send(text: String): Boolean {
        val clean = text.trim().take(WearLink.MAX_NOTE_CHARS)
        return clean.isNotEmpty() && deliver(WatchNote(newId(), clean, watchName()))
    }

    suspend fun retry(): Boolean = current.value.unsent?.let { deliver(it) } ?: false

    /** The id stays with the note, so one that did arrive without an answer is not posted a second time. */
    private suspend fun deliver(note: WatchNote): Boolean {
        current.update { it.copy(unsent = note) }
        val sent = confirmed(WearLink.NOTE, WearLink.encode(WatchNote.serializer(), note))
        if (sent) current.update { if (it.unsent == note) it.copy(unsent = null) else it }
        return sent
    }

    suspend fun check(postId: String, itemId: String, done: Boolean): Boolean {
        tick(postId, itemId, done)
        val taken = confirmed(WearLink.CHECK, WearLink.encode(WatchCheck.serializer(), WatchCheck(itemId, done)))
        if (!taken) tick(postId, itemId, !done)
        return taken
    }

    suspend fun ring(deviceId: String): Boolean =
        confirmed(WearLink.RING, WearLink.encode(WatchRing.serializer(), WatchRing(deviceId)))

    private suspend fun confirmed(path: String, body: ByteArray): Boolean =
        WearLink.decode(WatchAnswer.serializer(), phone.ask(path, body))?.ok == true

    private fun tick(postId: String, itemId: String, done: Boolean) = current.update { state ->
        state.copy(board = state.board?.let { board ->
            board.copy(posts = board.posts.map { post ->
                if (post.id != postId) post
                else post.copy(checklist = post.checklist?.map { if (it.id == itemId) it.copy(done = done) else it })
            })
        })
    }

    private companion object {
        val NOTHING = ByteArray(0)
    }
}
