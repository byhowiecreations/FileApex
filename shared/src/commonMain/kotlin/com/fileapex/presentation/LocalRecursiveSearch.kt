package com.fileapex.presentation

import com.fileapex.io.*
import com.fileapex.data.settings.ExplorerSortMode
import com.fileapex.data.files.guessMimeType
import com.fileapex.data.files.isHiddenEntry
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.util.cancellableCatching

data class LocalSearchListing(
    val directories: List<RemoteFileItem> = emptyList(),
    val files: List<RemoteFileItem> = emptyList(),
    val truncated: Boolean = false
)

/** Bounded iterative search under a local folder root, skipping symlinks, and hidden entries unless [includeHidden]. */
object LocalRecursiveSearch {
    fun search(
        rootPath: String,
        query: String,
        mode: ExplorerSortMode,
        reversed: Boolean = false,
        includeHidden: Boolean = false,
        maxDepth: Int = 8,
        maxResults: Int = 400
    ): LocalSearchListing {
        val wanted = SearchQuery.parse(query)
        if (wanted.isEmpty || rootPath.isBlank()) return LocalSearchListing()
        val root = File(rootPath)
        if (!root.exists() || !root.isDirectory) return LocalSearchListing()

        val matchedDirs = mutableListOf<RemoteFileItem>()
        val matchedFiles = mutableListOf<RemoteFileItem>()
        var truncated = false
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)

        while (queue.isNotEmpty() && !truncated) {
            val (currentDir, depth) = queue.removeFirst()
            val children = currentDir.listFiles() ?: continue
            for (child in children) {
                val name = child.name
                if (!includeHidden && isHiddenEntry(name, dosHidden = child.isHidden)) continue
                val isSymlink = cancellableCatching("LocalRecursiveSearch search") { child.isSymbolicLink }.getOrDefault(true)
                if (isSymlink) continue

                val isDir = child.isDirectory
                val sizeBytes = if (isDir) null else child.length()
                if (wanted.matches(listOf(name), name.takeUnless { isDir }, sizeBytes)) {
                    val item = RemoteFileItem(
                        name = name,
                        absolutePath = child.absolutePath,
                        sizeBytes = sizeBytes ?: 0L,
                        lastModified = child.lastModified(),
                        isDirectory = isDir,
                        mimeType = if (isDir) "inode/directory" else guessMimeType(name)
                    )
                    if (isDir) matchedDirs += item else matchedFiles += item
                    if (matchedDirs.size + matchedFiles.size >= maxResults) {
                        truncated = true
                        break
                    }
                }
                if (isDir && depth < maxDepth) {
                    queue.add(child to (depth + 1))
                }
            }
        }

        return LocalSearchListing(
            directories = ExplorerListOrdering.apply(matchedDirs, query = "", mode = mode, reversed = reversed),
            files = ExplorerListOrdering.apply(matchedFiles, query = "", mode = mode, reversed = reversed),
            truncated = truncated
        )
    }
}
