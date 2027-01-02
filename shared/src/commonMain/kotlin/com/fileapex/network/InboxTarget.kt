package com.fileapex.network

import com.fileapex.platform.storableEntryName
import com.fileapex.platform.storableLocalPath
import com.fileapex.util.PathUtils

/**
 * "Put it in your own receive folder." A sender that has no folder in mind names the destination `@inbox/<name>` and
 * the receiver decides where that is, so no device has to know another device's folders or platform. A folder the
 * user browsed to on the receiver is still an absolute path from its own listing and passes through unchanged,
 * with any segment this computer cannot store cleaned to a safe name.
 */
object InboxTarget {
    const val ROOT = "@inbox"

    fun isInbox(raw: String): Boolean = raw == ROOT || raw.startsWith("$ROOT/") || raw.startsWith("$ROOT\\")

    /** True for `@inbox/<folder>/<name>`: the file belongs to a folder that was sent whole. */
    fun namesFolder(raw: String): Boolean = isInbox(raw) && raw.removePrefix(ROOT).split('/', '\\').count { it.isNotEmpty() } > 1

    /** The absolute path under [inboxDir], the input itself for an ordinary path, or null when it climbs out. */
    fun resolve(raw: String, inboxDir: String): String? {
        if (!isInbox(raw)) return storableLocalPath(raw)
        val parts = raw.removePrefix(ROOT).split('/', '\\').filter { it.isNotEmpty() }
        if (parts.any { it == ".." }) return null
        if (parts.isEmpty()) return inboxDir
        val cleaned = parts.map { storableEntryName(it, inboxDir) }
        return PathUtils.join(inboxDir, cleaned.joinToString("/"))
    }
}
