package com.fileapex.platform

import com.fileapex.data.files.guessMimeType
import com.fileapex.data.files.isHiddenDotName
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.io.File
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.isSymbolicLink
import com.fileapex.io.lastModified
import com.fileapex.io.length
import com.fileapex.io.listFiles
import com.fileapex.io.name
import com.fileapex.io.path

actual fun fastScanDirectory(absolutePath: String, includeHidden: Boolean): Pair<List<RemoteFileItem>, List<RemoteFileItem>> {
    PhotosLibrary.scan(absolutePath)?.let { return it }
    val directory = File(absolutePath)
    check(directory.exists()) { "Path does not exist: $absolutePath" }
    check(directory.isDirectory) { "Not a directory: $absolutePath" }
    val folders = ArrayList<RemoteFileItem>(64)
    val files = ArrayList<RemoteFileItem>(128)
    for (entry in directory.listFiles() ?: throw FolderUnreadableException()) {
        val name = entry.name
        if (!includeHidden && isHiddenDotName(name)) continue
        // A link to a folder is listed as a file, as on desktop, so a browse never walks out of the tree through it.
        val isFolder = entry.isDirectory && !entry.isSymbolicLink
        val item = RemoteFileItem(
            name = name,
            absolutePath = entry.path,
            sizeBytes = if (isFolder) 0L else entry.length().coerceAtLeast(0L),
            lastModified = entry.lastModified(),
            isDirectory = isFolder,
            mimeType = if (isFolder) "inode/directory" else guessMimeType(name)
        )
        if (isFolder) folders.add(item) else files.add(item)
    }
    folders.sortBy { it.name.lowercase() }
    files.sortBy { it.name.lowercase() }
    return folders to files
}

actual suspend fun prepareLocalDirectoryAccess(absolutePath: String) {}

actual suspend fun prepareLocalFileAccess(absolutePath: String) = PhotosLibrary.materialize(absolutePath)

actual fun virtualFolderItemCount(absolutePath: String): Int? = PhotosLibrary.itemCount(absolutePath)

actual fun scanVirtualFolder(absolutePath: String): Pair<List<RemoteFileItem>, List<RemoteFileItem>>? = PhotosLibrary.scan(absolutePath)

actual fun holdLocalFile(absolutePath: String) = PhotosLibrary.hold(absolutePath)

actual fun releaseLocalFile(absolutePath: String, keep: Boolean) = PhotosLibrary.release(absolutePath, keep)
