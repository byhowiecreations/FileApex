package com.fileapex.platform

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

actual fun renameLocalEntry(absolutePath: String, newName: String): String {
    val trimmed = validEntryName(newName)
    val source = File(absolutePath)
    val dest = File(source.parentFile, trimmed)
    if (dest.exists()) error("already exists")
    if (!source.renameTo(dest)) error("rename failed")
    MediaScanHooks.notifyWritten(dest.absolutePath)
    return dest.absolutePath
}

actual fun zipLocalEntries(absolutePaths: List<String>, destinationDirectory: String, archiveBaseName: String): String {
    val zipFile = File(UniqueFileNames.resolveInDirectory(destinationDirectory, validEntryName(archiveBaseName) + ".zip"))
    // Written beside the target and renamed at the end, so a failed zip never leaves a broken archive under the real name.
    val partial = File(zipFile.parentFile, zipFile.name + ".part")
    try {
        ZipOutputStream(FileOutputStream(partial)).use { zip ->
            for (path in absolutePaths) {
                val source = File(path)
                source.walkTopDown().filter { it.isFile }.forEach { file ->
                    val inner = source.parentFile!!.toPath().relativize(file.toPath()).toString().replace('\\', '/')
                    zip.putNextEntry(ZipEntry(inner))
                    file.inputStream().use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        if (!partial.renameTo(zipFile)) error("zip failed")
    } finally {
        partial.delete()
    }
    return zipFile.absolutePath
}

actual fun unzipLocalEntry(absolutePath: String): String {
    val zipFile = File(absolutePath)
    val available = (zipFile.absoluteFile.parentFile ?: zipFile).usableSpace
    return extractZipSafely(zipFile, ZipExtractLimits(), available)
}

actual fun createLocalFolder(parentDirectory: String, name: String): String {
    val folder = File(parentDirectory, validEntryName(name))
    if (folder.exists()) error("already exists")
    if (!folder.mkdir()) error("create failed")
    return folder.absolutePath
}

private fun validEntryName(name: String): String {
    if (!isValidEntryName(name)) error("invalid name")
    return name.trim()
}

actual fun moveLocalEntryInto(absolutePath: String, destinationDirectory: String, targetName: String) {
    val source = File(absolutePath)
    val destDir = File(destinationDirectory)
    if (!source.exists()) return
    destDir.mkdirs()
    val dest = File(destDir, validEntryName(targetName))
    if (source.canonicalPath == dest.canonicalPath) return
    if (source.isDirectory && dest.canonicalPath.startsWith(source.canonicalPath + File.separator)) {
        error("cannot move into itself")
    }
    if (dest.exists()) error("already exists")
    if (!source.renameTo(dest)) {
        val copied = try {
            source.copyRecursively(dest, overwrite = false)
        } catch (error: java.io.IOException) {
            dest.deleteRecursively()
            throw error
        }
        if (!copied || treeSize(source) != treeSize(dest)) {
            dest.deleteRecursively()
            error("move failed")
        }
        if (!source.deleteRecursively()) error("move failed")
    }
    MediaScanHooks.notifyWritten(dest.absolutePath)
}

/** File count and total bytes under [root], for checking a copy before its source is removed. */
private fun treeSize(root: File): Pair<Int, Long> {
    val files = root.walkTopDown().filter { it.isFile }.toList()
    return files.size to files.sumOf { it.length() }
}

actual fun copyLocalEntryInto(absolutePath: String, destinationDirectory: String) {
    val source = File(absolutePath)
    val destDir = File(destinationDirectory)
    destDir.mkdirs()
    val dest = File(destDir, source.name)
    if (source.isDirectory) {
        source.copyRecursively(dest, overwrite = false)
    } else {
        source.copyTo(dest, overwrite = false)
    }
    MediaScanHooks.notifyWritten(dest.absolutePath)
}

actual fun measureLocalEntries(absolutePaths: List<String>): LocalEntriesSize {
    var files = 0
    var folders = 0
    var bytes = 0L
    for (path in absolutePaths) {
        File(path).walkTopDown().forEach { entry ->
            if (entry.isDirectory) folders++ else { files++; bytes += entry.length() }
        }
    }
    return LocalEntriesSize(files, folders, bytes)
}

/** The file system's creation time; where it keeps none the JDK reports the modified time instead. */
internal fun localCreatedEpochMs(file: File): Long? =
    java.nio.file.Files.readAttributes(file.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java)
        .creationTime().toMillis().takeIf { it > 0L }

actual fun composedAccents(text: String): String = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
