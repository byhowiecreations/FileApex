package com.fileapex.data.files

import java.io.File

/**
 * How many entries a local folder shows, for the line under folder rows. One entry per folder, replaced when the
 * folder's modified time changes (adding or removing an entry changes it), least recently used dropped past [capacity].
 */
class FolderItemCounts(private val capacity: Int = 512) {
    private data class Counted(val modifiedEpochMs: Long, val includeHidden: Boolean, val count: Int)

    private val cache = object : LinkedHashMap<String, Counted>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Counted>): Boolean = size > capacity
    }

    /** Null when the folder cannot be listed. Blocking: call off the main thread. */
    fun count(path: String, modifiedEpochMs: Long, includeHidden: Boolean): Int? {
        synchronized(cache) {
            cache[path]?.takeIf { it.modifiedEpochMs == modifiedEpochMs && it.includeHidden == includeHidden }?.let { return it.count }
        }
        val folder = File(path)
        val names = folder.list() ?: return null
        // File.isHidden reads the Windows hidden attribute there and only checks the dot elsewhere, so this matches the listing.
        val count = if (includeHidden) names.size else names.count { !isHiddenEntry(it, File(folder, it).isHidden) }
        synchronized(cache) { cache[path] = Counted(modifiedEpochMs, includeHidden, count) }
        return count
    }

    fun cachedEntries(): Int = synchronized(cache) { cache.size }

    companion object {
        /** The one cache the explorer rows share, so scrolling back does not list a folder again. */
        val shared = FolderItemCounts()
    }
}
