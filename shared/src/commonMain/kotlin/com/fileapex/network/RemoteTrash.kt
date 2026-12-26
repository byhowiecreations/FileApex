package com.fileapex.network

import com.fileapex.io.File
import com.fileapex.io.parent
import com.fileapex.util.PermanentDelete
import com.fileapex.platform.TrashUndo
import com.fileapex.platform.prepareTrashUndo
import com.fileapex.platform.trashLocalEntriesQuietly
import com.fileapex.util.cancellableCatching

/** This device's trash for deletes sent by other devices, and what they may still take back from it. */
internal class RemoteTrash(
    private val trash: (List<String>) -> Unit = ::trashLocalEntriesQuietly,
    private val prepareUndo: (List<String>) -> () -> TrashUndo? = ::prepareTrashUndo,
    private val undos: RemoteTrashUndos = RemoteTrashUndos()
) {
    class Result(val outcome: RemoteDeletePolicy.Outcome, val undoToken: String?)

    /** Blocking. The token is null when the item cannot come back, and for a caller without a proven identity ([peerId] null). */
    fun delete(path: String, permanent: Boolean, peerId: String?, changed: (List<String>) -> Unit): Result {
        // A permanent delete may skip the trash; an older item of the same path must not be offered for it.
        val undoAfter = if (permanent || peerId == null) null else cancellableCatching("RemoteTrash prepareUndo") { prepareUndo(listOf(path)) }.getOrNull()
        val outcome = RemoteDeletePolicy.delete(path, permanent, trash, PermanentDelete::run, changed)
        if (outcome != RemoteDeletePolicy.Outcome.Deleted || undoAfter == null || peerId == null) return Result(outcome, null)
        val undo = cancellableCatching("RemoteTrash undo") { undoAfter() }.getOrNull() ?: return Result(outcome, null)
        val token = undos.keep(peerId) {
            undo.putBack()
            changed(listOfNotNull(File(path).parent))
        }
        return Result(outcome, token)
    }

    /** Blocking. False when there is nothing to give back for [token]. */
    fun restore(peerId: String, token: String): Boolean {
        (undos.take(peerId, token) ?: return false).putBack()
        return true
    }

    companion object {
        /** Leads the token in the answer to a delete. Devices from before 0.24.6 answer without it. */
        const val UNDO_PREFIX = "undo:"
        const val UNDO_GONE = "undo_gone"
    }
}
