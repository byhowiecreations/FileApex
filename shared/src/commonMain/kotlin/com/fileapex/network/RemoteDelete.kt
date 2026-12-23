package com.fileapex.network

import com.fileapex.io.*
import com.fileapex.util.cancellableCatching

/** Raised on the sender when the other device could not move an item to its trash and has deleted nothing. */
class RemoteTrashUnavailableException(message: String) : IllegalStateException(message)

/** Server side of a delete sent by another device: trash first, permanent only after the trash failed and the sender asked. */
internal object RemoteDeletePolicy {
    const val TRASH_UNAVAILABLE = "trash_unavailable"

    enum class Outcome { Deleted, TrashUnavailable }

    fun delete(
        path: String,
        permanent: Boolean,
        trash: (List<String>) -> Unit,
        purge: (List<String>) -> Unit,
        changed: (List<String>) -> Unit = {}
    ): Outcome {
        if (cancellableCatching("RemoteDelete trash") { trash(listOf(path)) }.isFailure) {
            if (!permanent) return Outcome.TrashUnavailable
            purge(listOf(path))
        }
        changed(listOfNotNull(File(path).parent))
        return Outcome.Deleted
    }
}
