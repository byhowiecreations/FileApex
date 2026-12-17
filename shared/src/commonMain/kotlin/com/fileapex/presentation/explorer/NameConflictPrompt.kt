package com.fileapex.presentation.explorer

import com.fileapex.data.files.NameConflictChoice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Asks the user about each clashing name in turn; "apply to all" answers the rest. One question at a time. */
class NameConflictPrompt {
    data class Ask(val name: String, val remaining: Int)

    private data class Answer(val choice: NameConflictChoice, val applyToAll: Boolean)

    private val _ask = MutableStateFlow<Ask?>(null)
    val ask: StateFlow<Ask?> = _ask.asStateFlow()
    private val turn = Mutex()
    private var pending: CompletableDeferred<Answer?>? = null

    /** @return a choice for every name, or null when the user cancelled. */
    suspend fun choose(names: List<String>): Map<String, NameConflictChoice>? = turn.withLock {
        val chosen = LinkedHashMap<String, NameConflictChoice>()
        for ((index, name) in names.withIndex()) {
            val reply = CompletableDeferred<Answer?>()
            pending = reply
            _ask.value = Ask(name, names.size - index)
            val answer = try {
                reply.await()
            } finally {
                pending = null
                _ask.value = null
            } ?: return@withLock null
            if (answer.applyToAll) {
                names.drop(index).forEach { chosen[it] = answer.choice }
                break
            }
            chosen[name] = answer.choice
        }
        chosen
    }

    fun answer(choice: NameConflictChoice, applyToAll: Boolean) {
        pending?.complete(Answer(choice, applyToAll))
    }

    fun cancel() {
        pending?.complete(null)
    }
}
