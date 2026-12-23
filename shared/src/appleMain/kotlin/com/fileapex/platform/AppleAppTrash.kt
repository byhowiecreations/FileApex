@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.data.seal.SealedFiles
import com.fileapex.i18n.AppI18n
import com.fileapex.io.File
import com.fileapex.io.delete
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.isFile
import com.fileapex.io.length
import com.fileapex.io.lastModified
import com.fileapex.io.mkdirs
import com.fileapex.io.name
import com.fileapex.io.path
import com.fileapex.io.listFiles
import com.fileapex.io.parentFile
import com.fileapex.util.cancellableCatching
import com.fileapex.util.randomUuidString
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSError
import platform.Foundation.NSFileManager

private const val INDEX_PURPOSE = "trash-index"

/**
 * iOS has no volume trash, so removed items are parked in the app's own folder: `<root>/<id>/<name>` with the original
 * location and time in a sealed `<root>/<id>.index`. It stays out of Documents, so the Files app and scans never show it.
 */
internal class AppleAppTrash(private val root: File, private val restoreFallback: () -> File = { File(documentsDirectory()) }) {
    fun trash(paths: List<String>) {
        for (path in paths) {
            val source = File(path)
            if (!source.exists()) continue
            val id = randomUuidString()
            val folder = File(root.path + "/" + id).also { it.mkdirs() }
            if (!move(source, File(folder.path + "/" + source.name))) {
                folder.delete()
                error(AppI18n.t("trash_failed"))
            }
            writeIndex(id, path, nowMillis())
        }
    }

    fun list(): List<TrashedEntry> = (root.listFiles().orEmpty()).filter { it.isDirectory }.mapNotNull { folder ->
        val item = folder.listFiles()?.firstOrNull() ?: return@mapNotNull null
        val index = readIndex(folder.name)
        TrashedEntry(
            id = folder.name,
            name = item.name,
            sizeBytes = sizeOf(item),
            trashedAtMillis = index?.second ?: folder.lastModified(),
            originalPath = index?.first,
            isDirectory = item.isDirectory
        )
    }.sortedByDescending { it.trashedAtMillis }

    fun restore(ids: List<String>) {
        for (id in ids) {
            val folder = File(root.path + "/" + id)
            val item = folder.listFiles()?.firstOrNull() ?: continue
            val original = readIndex(id)?.first?.let(::File)
            val destination = uniqueDestination(original?.parentFile ?: restoreFallback(), original?.name ?: item.name)
            destination.parentFile?.mkdirs()
            if (!move(item, destination)) error(AppI18n.t("trash_failed"))
            discard(id)
        }
    }

    fun purge(ids: List<String>) = ids.forEach(::discard)

    private fun discard(id: String) {
        remove(File(root.path + "/" + id))
        File(root.path + "/" + id + ".index").delete()
    }

    private fun indexFile(id: String) = File(root.path + "/" + id + ".index")

    private fun writeIndex(id: String, originalPath: String, trashedAtMillis: Long) {
        SealedFiles.writeFile(indexFile(id), INDEX_PURPOSE, "$originalPath\n$trashedAtMillis")
    }

    private fun readIndex(id: String): Pair<String, Long>? {
        val text = SealedFiles.readFile(indexFile(id), INDEX_PURPOSE)
        val at = text.lastIndexOf('\n')
        if (at < 0) return null
        val millis = text.substring(at + 1).toLongOrNull() ?: return null
        return text.substring(0, at) to millis
    }

    private fun uniqueDestination(folder: File, name: String): File {
        var candidate = File(folder.path + "/" + name)
        if (!candidate.exists()) return candidate
        val stem = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var n = 1
        while (candidate.exists()) candidate = File(folder.path + "/" + stem + " (" + n++ + ")" + ext)
        return candidate
    }
}

private fun nowMillis(): Long = currentTimeMillis()

private fun move(from: File, to: File): Boolean = memScoped {
    val error = alloc<ObjCObjectVar<NSError?>>()
    NSFileManager.defaultManager.moveItemAtPath(from.path, to.path, error.ptr).also {
        if (!it) println("AppleAppTrash: move failed - ${error.value?.localizedDescription}")
    }
}

private fun remove(file: File) {
    if (!file.exists()) return
    memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        if (!NSFileManager.defaultManager.removeItemAtPath(file.path, error.ptr)) {
            println("AppleAppTrash: remove failed - ${error.value?.localizedDescription}")
            error(AppI18n.t("trash_failed"))
        }
    }
}

/** A file's length, or the total of every file under a folder. */
private fun sizeOf(item: File): Long = if (item.isFile) item.length() else walkStorageFiles(item, includeEmpty = true).sumOf { it.sizeBytes }
