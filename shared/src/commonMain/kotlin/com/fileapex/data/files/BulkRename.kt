package com.fileapex.data.files

import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** The entry at [path] gets [newName] in the folder it is in. */
data class RenameStep(val path: String, val newName: String) {
    val name: String get() = path.drop(folder.length)
    val result: String get() = folder + newName
    private val folder: String get() = path.take(maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1)
}

/**
 * Renames several entries, all of them or none: a failure puts back what was already done. Names may trade places.
 * [rename] acts on this device or on another one; a name in use is its error, never an overwrite.
 */
object BulkRename {
    private const val PASSING_NAME = ".renaming"

    /** The steps for [undo], which takes the whole run back. */
    suspend fun run(steps: List<RenameStep>, rename: suspend (path: String, newName: String) -> Unit): List<RenameStep> {
        // Deepest first: renaming a folder changes the path of what is inside it.
        val pending = steps.filter { it.name != it.newName }.sortedByDescending { step -> step.path.count { it == '/' || it == '\\' } }.toMutableList()
        val done = Done(rename)
        done.orPutBack {
            // Compared without case, because Mac and Windows hold "a" and "A" for one name.
            val held = pending.mapTo(HashSet()) { it.path.lowercase() }
            while (pending.isNotEmpty()) {
                val waiting = pending.toList()
                for (next in waiting) {
                    if (next.result.lowercase() in held) continue
                    step(next)
                    held -= next.path.lowercase()
                    pending -= next
                }
                if (pending.size < waiting.size) continue
                val blocked = pending.first()
                val passing = RenameStep(blocked.path, blocked.name + PASSING_NAME)
                step(passing)
                held -= blocked.path.lowercase()
                pending[0] = RenameStep(passing.result, blocked.newName)
            }
        }
        return done.back.toList()
    }

    suspend fun undo(back: List<RenameStep>, rename: suspend (path: String, newName: String) -> Unit) =
        Done(rename).orPutBack { back.asReversed().forEach { step(it) } }

    private class Done(private val rename: suspend (String, String) -> Unit) {
        val back = mutableListOf<RenameStep>()

        suspend fun step(step: RenameStep) {
            rename(step.path, step.newName)
            back += RenameStep(step.result, step.name)
        }

        suspend fun orPutBack(work: suspend Done.() -> Unit) {
            var finished = false
            try {
                work()
                finished = true
            } finally {
                if (!finished) withContext(NonCancellable) {
                    back.asReversed().forEach { cancellableCatching("BulkRename put back") { rename(it.path, it.newName) } }
                }
            }
        }
    }
}
