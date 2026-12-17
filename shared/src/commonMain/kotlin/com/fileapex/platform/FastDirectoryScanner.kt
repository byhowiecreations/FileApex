package com.fileapex.platform

import com.fileapex.domain.model.RemoteFileItem

/** Folders and files of [absolutePath], each sorted by name; hidden entries only when [includeHidden]. */
expect fun fastScanDirectory(absolutePath: String, includeHidden: Boolean = false): Pair<List<RemoteFileItem>, List<RemoteFileItem>>

/**
 * First touch of a protected folder (Desktop, Documents, Downloads).
 * On macOS this must run on the UI thread or the Allow dialog waits several seconds.
 */
expect suspend fun prepareLocalDirectoryAccess(absolutePath: String)
