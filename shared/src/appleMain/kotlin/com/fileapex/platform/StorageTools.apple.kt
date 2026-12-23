@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.data.files.guessMimeType
import com.fileapex.io.File
import com.fileapex.io.lastModified
import com.fileapex.io.listFiles
import com.fileapex.io.name
import com.fileapex.io.path
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSFileSystemSize
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSNumber
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.isFile
import com.fileapex.io.length
import com.fileapex.io.openSource
import com.fileapex.security.crypto.Sha256Digest
import com.fileapex.util.cancellableCatching

actual fun fileDigest(path: String, maxBytes: Long): String? = cancellableCatching("StorageTools fileDigest") {
    val digest = Sha256Digest()
    File(path).openSource().use { input ->
        val buffer = ByteArray(DIGEST_BUFFER_BYTES)
        var remaining = if (maxBytes < 0) Long.MAX_VALUE else maxBytes
        while (remaining > 0) {
            val read = input.readAtMostTo(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read <= 0) break
            digest.update(buffer, 0, read)
            remaining -= read
        }
    }
    digest.digest().toHexString()
}.getOrNull()

private const val DIGEST_BUFFER_BYTES = 64 * 1024

actual fun localPathInfo(path: String): LocalPathInfo? {
    val file = File(path)
    return if (file.exists()) LocalPathInfo(file.isDirectory, if (file.isFile) file.length() else 0L) else null
}

actual fun storageToolsSupported(): Boolean = true

private val appTrash by lazy { AppleAppTrash(File(File(appSupportDirectory()), "trash")) }

actual fun queryStorageUsage(): StorageUsage = platformStorageUsage()

internal fun platformStorageUsage(): StorageUsage {
    val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath(NSHomeDirectory(), null)
    val total = (attributes?.get(NSFileSystemSize) as? NSNumber)?.longLongValue ?: 0L
    val free = (attributes?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: 0L
    val advertised = advertisedStorageBytes(total)
    return StorageUsage(totalBytes = advertised, usedBytes = (advertised - free).coerceIn(0L, advertised))
}

/** Every non-empty visible file under [root]: hidden files and folders are skipped, as the app's own data is never shown. */
internal fun walkStorageFiles(root: File, includeEmpty: Boolean = false): List<StorageFileEntry> {
    val found = ArrayList<StorageFileEntry>()
    fun visit(dir: File) {
        for (child in dir.listFiles().orEmpty()) {
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) visit(child)
            else if (child.isFile && (includeEmpty || child.length() > 0)) {
                found += StorageFileEntry(child.path, child.name, child.length(), child.lastModified(), guessMimeType(child.name))
            }
        }
    }
    visit(root)
    return found
}

actual fun scanStorage(): StorageScan {
    val everything = walkStorageFiles(File(documentsDirectory()))
    val grouped = HashMap<StorageCategory, MutableList<StorageFileEntry>>()
    for (entry in everything) {
        val category = StorageCategory.of(entry.name, entry.mimeType) ?: continue
        grouped.getOrPut(category) { ArrayList() } += entry
    }
    val bySize = compareByDescending<StorageFileEntry> { it.sizeBytes }
    return StorageScan(
        usage = platformStorageUsage(),
        byCategory = StorageCategory.entries.associateWith { (grouped[it] ?: emptyList<StorageFileEntry>()).sortedWith(bySize) },
        largest = everything.sortedWith(bySize).take(LARGEST_FILES),
        everything = everything
    )
}

private const val LARGEST_FILES = 500

actual fun listTrashed(): List<TrashedEntry> = appTrash.list()

actual fun restoreTrashed(ids: List<String>): Boolean {
    appTrash.restore(ids)
    return true
}

actual fun purgeTrashed(ids: List<String>): Boolean {
    appTrash.purge(ids)
    return true
}

internal fun trashIntoApp(paths: List<String>) = appTrash.trash(paths)
