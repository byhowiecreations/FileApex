package com.fileapex.network

import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.isValidEntryName
import com.fileapex.platform.moveLocalEntryInto
import com.fileapex.platform.renameLocalEntry
import com.fileapex.platform.trashLocalEntriesQuietly
import com.fileapex.util.PathUtils
import com.fileapex.util.cancellableCatching
import com.fileapex.io.*

/** Server side of a rename or move sent by another device. Callers have already checked that the paths are inside what is shared. */
internal object RemoteFileManage {
    const val INVALID_NAME = "invalid_name"
    const val ALREADY_EXISTS = "already_exists"
    const val NOT_FOUND = "not_found"
    const val INTO_ITSELF = "into_itself"

    enum class Outcome { Done, InvalidName, Exists, NotFound, IntoItself, TrashUnavailable }

    /** What a move does when the destination already has the name: refuse, land under a free name, or swap the old item out through the trash. */
    enum class Conflict {
        Refuse, KeepBoth, Replace;

        companion object {
            fun parse(value: String?) = when (value) {
                "replace" -> Replace
                "keepBoth" -> KeepBoth
                else -> Refuse
            }
        }
    }

    /** [changed] gets the folders whose contents just changed, only when something did. */
    fun rename(path: String, newName: String, changed: (List<String>) -> Unit = {}): Outcome {
        if (!isValidEntryName(newName)) return Outcome.InvalidName
        val source = File(path)
        if (!source.exists()) return Outcome.NotFound
        val parent = source.parentFile ?: return Outcome.NotFound
        if (File(parent, newName.trim()).exists()) return Outcome.Exists
        renameLocalEntry(path, newName)
        changed(listOfNotNull(source.parent))
        return Outcome.Done
    }

    fun move(
        sourcePath: String,
        destinationDirectory: String,
        conflict: Conflict = Conflict.Refuse,
        trash: (List<String>) -> Unit = ::trashLocalEntriesQuietly,
        changed: (List<String>) -> Unit = {}
    ): Outcome {
        val source = File(sourcePath)
        val directory = File(destinationDirectory)
        if (!source.exists() || !directory.isDirectory) return Outcome.NotFound
        if (source.isDirectory && PathUtils.isWithinRoot(directory.canonicalPath, source.canonicalPath)) {
            return Outcome.IntoItself
        }
        val finalPath = PathUtils.join(destinationDirectory, source.name)
        val clash = File(finalPath).exists()
        if (clash && conflict == Conflict.Refuse) return Outcome.Exists
        val landed = if (clash) UniqueFileNames.resolveInDirectory(destinationDirectory, source.name) else finalPath
        moveLocalEntryInto(sourcePath, destinationDirectory, landed.substringAfterLast('/').substringAfterLast('\\'))
        var outcome = Outcome.Done
        if (clash && conflict == Conflict.Replace) {
            // The old item goes only after the new one is in place, so a failing trash costs nothing.
            if (cancellableCatching("RemoteFileManage replace trash") { trash(listOf(finalPath)) }.isFailure) outcome = Outcome.TrashUnavailable else renameLocalEntry(landed, source.name)
        }
        changed(listOfNotNull(source.parent, destinationDirectory))
        return outcome
    }
}
