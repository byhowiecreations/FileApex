package com.fileapex.data.files

import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.renameLocalEntry
import com.fileapex.util.PathUtils
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

enum class NameConflictChoice { Replace, KeepBoth, Skip }

/**
 * Where a moved, copied or pasted item lands when its name is already taken in the destination folder.
 * Replace first lands under a free name and only swaps in once the new item is complete, so a failed or
 * cancelled copy never costs the old one.
 */
object NameConflicts {
    fun clashes(directory: String, names: List<String>): List<String> =
        names.filter { SystemFileSystem.exists(Path(PathUtils.join(directory, it))) }

    /** Null means skip. [choice] is null for a name that did not clash. */
    fun landingPath(
        directory: String,
        name: String,
        choice: NameConflictChoice?,
        reserved: Set<String> = emptySet()
    ): String? = when (choice) {
        NameConflictChoice.Skip -> null
        null, NameConflictChoice.KeepBoth, NameConflictChoice.Replace ->
            UniqueFileNames.resolveInDirectory(directory, name, reserved)
    }

    /** Puts the item at [landed] in the place of [finalPath]; the old item goes to [trash] only after the new one is complete. */
    fun finishReplace(landed: String, finalPath: String, trash: (List<String>) -> Unit) {
        if (landed == finalPath) return
        if (SystemFileSystem.exists(Path(finalPath))) trash(listOf(finalPath))
        renameLocalEntry(landed, finalPath.substringAfterLast('/').substringAfterLast('\\'))
    }
}
