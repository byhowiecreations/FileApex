package com.fileapex.platform

import com.fileapex.data.files.guessMimeType
import com.fileapex.data.files.isHiddenDotName
import com.fileapex.data.files.isHiddenEntry
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.util.cancellableCatching
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.DosFileAttributes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual suspend fun prepareLocalDirectoryAccess(absolutePath: String) {
    withContext(Dispatchers.Main) {
        cancellableCatching("FastDirectoryScanner prepareLocalDirectoryAccess") {
            Files.newDirectoryStream(Paths.get(absolutePath)).close()
        }
    }
}

private val attributeView: Class<out BasicFileAttributes> =
    if (DesktopPlatformPaths.isWindows()) DosFileAttributes::class.java else BasicFileAttributes::class.java

actual fun fastScanDirectory(absolutePath: String, includeHidden: Boolean): Pair<List<RemoteFileItem>, List<RemoteFileItem>> {
    val dirPath = Paths.get(absolutePath)
    if (!Files.exists(dirPath)) error("Path does not exist: $absolutePath")
    if (!Files.isDirectory(dirPath)) error("Not a directory: $absolutePath")

    val dirsList = ArrayList<RemoteFileItem>(64)
    val filesList = ArrayList<RemoteFileItem>(128)

    val listing = try {
        Files.newDirectoryStream(dirPath)
    } catch (_: AccessDeniedException) {
        throw FolderUnreadableException()
    }
    listing.use { stream ->
        for (entry in stream) {
            val fileName = entry.fileName?.toString() ?: continue
            if (!includeHidden && isHiddenDotName(fileName)) continue

            // One stat per entry; on Windows the DOS view also carries the hidden attribute.
            val attrs = cancellableCatching("FastDirectoryScanner fastScanDirectory") {
                Files.readAttributes(entry, attributeView, LinkOption.NOFOLLOW_LINKS)
            }.getOrNull()
            if (!includeHidden && isHiddenEntry(fileName, dosHidden = (attrs as? DosFileAttributes)?.isHidden == true)) continue

            val isDir = attrs?.isDirectory ?: Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)
            val size = if (isDir) 0L else (attrs?.size() ?: cancellableCatching("FastDirectoryScanner fastScanDirectory 2") { Files.size(entry) }.getOrDefault(0L)).coerceAtLeast(0L)
            val lastModified = attrs?.lastModifiedTime()?.toMillis() ?: 0L
            val fullPath = entry.toAbsolutePath().toString()

            val item = RemoteFileItem(
                name = fileName,
                absolutePath = fullPath,
                sizeBytes = size,
                lastModified = lastModified,
                isDirectory = isDir,
                mimeType = if (isDir) "inode/directory" else guessMimeType(fileName)
            )

            if (isDir) {
                dirsList.add(item)
            } else {
                filesList.add(item)
            }
        }
    }

    dirsList.sortBy { it.name.lowercase() }
    filesList.sortBy { it.name.lowercase() }

    return dirsList to filesList
}

actual suspend fun prepareLocalFileAccess(absolutePath: String) {}

actual fun virtualFolderItemCount(absolutePath: String): Int? = null

actual fun scanVirtualFolder(absolutePath: String): Pair<List<RemoteFileItem>, List<RemoteFileItem>>? = null

actual fun holdLocalFile(absolutePath: String) {}

actual fun releaseLocalFile(absolutePath: String, keep: Boolean) {}
