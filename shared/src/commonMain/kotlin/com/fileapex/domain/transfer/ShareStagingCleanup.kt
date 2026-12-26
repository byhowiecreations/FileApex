package com.fileapex.domain.transfer

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import com.fileapex.util.cancellableCatching

/**
 * Android share-sheet files are copied into `files/share-staging/{sessionId}/` so sends can
 * stream by path. Those copies must live until the transfer (or queued drain) finishes.
 */
object ShareStagingCleanup {
    private const val MARKER = "/share-staging/"

    fun sessionRootForFile(absolutePath: String): String? {
        val idx = absolutePath.indexOf(MARKER)
        if (idx < 0) return null
        val afterMarker = absolutePath.substring(idx + MARKER.length)
        val sessionId = afterMarker.substringBefore('/').substringBefore('\\')
        if (sessionId.isEmpty()) return null
        return absolutePath.substring(0, idx + MARKER.length + sessionId.length)
    }

    /** Deletes the staged copies among [paths] that are not in [needed], then each session folder that is empty. */
    fun deleteUnused(paths: Collection<String>, needed: Set<String>) {
        val staged = paths.filter { sessionRootForFile(it) != null }.distinct()
        staged.filterNot { it in needed }.forEach { path ->
            cancellableCatching("ShareStagingCleanup: delete copy") { SystemFileSystem.delete(Path(path), mustExist = false) }
        }
        staged.mapNotNull(::sessionRootForFile).distinct().forEach { root ->
            cancellableCatching("ShareStagingCleanup: delete session") {
                val dir = Path(root)
                if (SystemFileSystem.exists(dir) && SystemFileSystem.list(dir).isEmpty()) SystemFileSystem.delete(dir)
            }
        }
    }

    fun deleteSessionRootsForPaths(paths: Iterable<String>) {
        paths.mapNotNull(::sessionRootForFile).distinct().forEach { root ->
            val dir = Path(root)
            if (!SystemFileSystem.exists(dir)) return@forEach
            cancellableCatching("ShareStagingCleanup: SystemFileSystem.list") {
                SystemFileSystem.list(dir).forEach { child ->
                    cancellableCatching("ShareStagingCleanup: SystemFileSystem.delete") { SystemFileSystem.delete(child) }
                }
                SystemFileSystem.delete(dir)
            }
        }
    }
}
