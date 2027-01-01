package com.fileapex.platform

import com.fileapex.domain.model.RemoteFileItem

/** Folders and files of [absolutePath], each sorted by name; hidden entries only when [includeHidden]. */
expect fun fastScanDirectory(absolutePath: String, includeHidden: Boolean = false): Pair<List<RemoteFileItem>, List<RemoteFileItem>>

/**
 * First touch of a protected folder (Desktop, Documents, Downloads).
 * On macOS this must run on the UI thread or the Allow dialog waits several seconds.
 */
expect suspend fun prepareLocalDirectoryAccess(absolutePath: String)

/** Makes the bytes of [absolutePath] readable; a no-op except for the iPhone's Photos drive, where an original is exported on first use. */
expect suspend fun prepareLocalFileAccess(absolutePath: String)

/** The number of entries in a folder that exists only as a listing (the iPhone's Photos albums); null for every real folder. */
expect fun virtualFolderItemCount(absolutePath: String): Int?

/** The listing of a folder that exists only as a listing (the iPhone's Media albums); null for every real folder. */
expect fun scanVirtualFolder(absolutePath: String): Pair<List<RemoteFileItem>, List<RemoteFileItem>>?

/** A send is reading [absolutePath]; an exported Photos original stays until every send of it calls [releaseLocalFile]. No-op elsewhere. */
expect fun holdLocalFile(absolutePath: String)

/** The reader that called [holdLocalFile] is done; the last release removes an exported Photos original from the cache unless [keep]. */
expect fun releaseLocalFile(absolutePath: String, keep: Boolean = false)

/** Runs [block] with the bytes of [absolutePath] in place. It is held first, so no other reader's end can remove it in between. */
suspend fun <T> withLocalFile(
    absolutePath: String,
    prepare: suspend (String) -> Unit = ::prepareLocalFileAccess,
    hold: (String) -> Unit = ::holdLocalFile,
    release: (String) -> Unit = { releaseLocalFile(it) },
    block: suspend () -> T
): T {
    hold(absolutePath)
    try {
        prepare(absolutePath)
        return block()
    } finally {
        release(absolutePath)
    }
}

/** The folder exists, but this app may not read it. Not an empty folder. */
class FolderUnreadableException : IllegalStateException("Folder cannot be read")
