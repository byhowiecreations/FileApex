package com.fileapex.data.files

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.platform.isValidEntryName

enum class RenameProblem { Invalid, Taken }

data class RenamePreview(val item: RemoteFileItem, val newName: String, val problem: RenameProblem?) {
    val changed: Boolean get() = newName != item.name
}

/** Works out the new names for a selection, before anything is renamed. */
object RenamePlan {
    const val COUNTER = "{n}"
    const val DATE = "{date}"

    /**
     * Every [find] in the name becomes [replacement], whatever its case; with no [find] the whole name is new. The
     * extension of a file is never touched. [COUNTER] counts in the order of [items], [DATE] is the day [dayOf] gives for
     * the item. [taken] are the names shown in the folder, the items' own included.
     */
    fun preview(items: List<RemoteFileItem>, find: String, replacement: String, taken: Set<String>, dayOf: (Long) -> String): List<RenamePreview> {
        val digits = items.size.toString().length
        val named = items.mapIndexed { index, item ->
            val extension = if (item.isDirectory) "" else extensionOf(item.name)
            val stem = item.name.removeSuffix(extension)
            val inserted = replacement.replace(COUNTER, (index + 1).toString().padStart(digits, '0')).replace(DATE, dayOf(item.lastModified))
            val newStem = when {
                find.isNotEmpty() -> stem.replace(find, inserted, ignoreCase = true)
                replacement.isEmpty() -> stem
                else -> inserted
            }
            Triple(item, if (newStem == stem) item.name else newStem.trim() + extension, newStem.isNotBlank())
        }
        val uses = named.groupingBy { (item, name) -> folderOf(item) + name.lowercase() }.eachCount()
        val renamed = named.filter { (item, name) -> item.name != name }.mapTo(HashSet()) { (item) -> item.name.lowercase() }
        val kept = taken.mapTo(HashSet()) { it.lowercase() } - renamed
        return named.map { (item, name, hasStem) ->
            val problem = when {
                name == item.name -> null
                !hasStem || !isValidEntryName(name, folderOf(item)) -> RenameProblem.Invalid
                uses.getValue(folderOf(item) + name.lowercase()) > 1 || name.lowercase() in kept -> RenameProblem.Taken
                else -> null
            }
            RenamePreview(item, name, problem)
        }
    }

    private fun folderOf(item: RemoteFileItem) = item.absolutePath.removeSuffix(item.name)

    private fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(dot) else ""
    }
}
