package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.copyTo
import com.fileapex.io.delete
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.isSymbolicLink
import com.fileapex.io.length
import com.fileapex.io.listFiles
import com.fileapex.io.mkdirs
import com.fileapex.io.path

/** Every entry under [root] including [root] itself, parents before children; symbolic links are entries, never followed. */
internal fun walkTree(root: File): List<File> {
    val result = ArrayList<File>()
    val pending = ArrayDeque<File>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        val entry = pending.removeFirst()
        result.add(entry)
        if (entry.isDirectory && !entry.isSymbolicLink) entry.listFiles()?.forEach { pending.addLast(it) }
    }
    return result
}

/** Copies a file or a folder to [target], which must not exist; a failure removes what it made. */
internal fun copyTree(source: File, target: File) {
    check(!target.exists()) { "already exists" }
    try {
        for (entry in walkTree(source)) {
            val relative = entry.path.removePrefix(source.path).trimStart('/')
            val destination = if (relative.isEmpty()) target else File(target, relative)
            if (entry.isDirectory && !entry.isSymbolicLink) check(destination.mkdirs() || destination.isDirectory) { "create failed" } else entry.copyTo(destination)
        }
    } catch (error: Exception) {
        deleteTree(target.path)
        throw error
    }
}

/** Removes a file or a folder with everything in it; false when anything stayed. */
internal fun deleteTree(path: String): Boolean {
    val root = File(path)
    if (!root.exists() && !root.isSymbolicLink) return true
    return walkTree(root).asReversed().map { it.delete() }.all { it }
}

internal fun treeSize(root: File): Pair<Int, Long> {
    val files = walkTree(root).filter { !it.isDirectory }
    return files.size to files.sumOf { it.length() }
}
