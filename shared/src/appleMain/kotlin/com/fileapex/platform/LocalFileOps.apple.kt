@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.canonicalPath
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.length
import com.fileapex.io.mkdirs
import com.fileapex.io.name
import com.fileapex.io.parentFile
import com.fileapex.io.path
import com.fileapex.io.renameTo
import com.fileapex.io.usableSpace
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSFileCreationDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.precomposedStringWithCanonicalMapping
import platform.Foundation.timeIntervalSince1970

private fun validEntryName(name: String): String {
    val trimmed = name.trim()
    check(trimmed.isNotEmpty() && trimmed != "." && trimmed != ".." && '/' !in trimmed && '\\' !in trimmed) { "invalid name" }
    return trimmed
}

actual fun renameLocalEntry(absolutePath: String, newName: String): String {
    val trimmed = validEntryName(newName)
    val source = File(absolutePath)
    val destination = File(checkNotNull(source.parentFile) { "no parent folder" }, trimmed)
    check(!destination.exists()) { "already exists" }
    check(source.renameTo(destination)) { "rename failed" }
    return destination.path
}

actual fun zipLocalEntries(absolutePaths: List<String>, destinationDirectory: String, archiveBaseName: String): String {
    val zip = File(UniqueFileNames.resolveInDirectory(destinationDirectory, validEntryName(archiveBaseName) + ".zip"))
    val partial = File(zip.path + ".part")
    try {
        writeZip(absolutePaths.map { File(it) }, partial)
        check(partial.renameTo(zip)) { "zip failed" }
    } finally {
        deleteTree(partial.path)
    }
    return zip.path
}

actual fun unzipLocalEntry(absolutePath: String): String {
    val zip = File(absolutePath)
    val available = checkNotNull(zip.parentFile) { "no parent folder" }.usableSpace
    return extractZipSafely(zip, ZipExtractLimits(), available)
}

actual fun createLocalFolder(parentDirectory: String, name: String): String {
    val folder = File(File(parentDirectory), validEntryName(name))
    check(!folder.exists()) { "already exists" }
    check(folder.mkdirs()) { "create failed" }
    return folder.path
}

actual fun copyLocalEntryInto(absolutePath: String, destinationDirectory: String) {
    val source = File(absolutePath)
    val destinationFolder = File(destinationDirectory)
    destinationFolder.mkdirs()
    copyTree(source, File(destinationFolder, source.name))
}

actual fun moveLocalEntryInto(absolutePath: String, destinationDirectory: String, targetName: String) {
    val source = File(absolutePath)
    val destinationFolder = File(destinationDirectory)
    if (!source.exists()) return
    destinationFolder.mkdirs()
    val destination = File(destinationFolder, validEntryName(targetName))
    if (source.canonicalPath == destination.canonicalPath) return
    check(!(source.isDirectory && destination.canonicalPath.startsWith(source.canonicalPath + "/"))) { "cannot move into itself" }
    check(!destination.exists()) { "already exists" }
    if (source.renameTo(destination)) return
    copyTree(source, destination)
    if (treeSize(source) != treeSize(destination)) {
        deleteTree(destination.path)
        error("move failed")
    }
    check(deleteTree(source.path)) { "move failed" }
}

actual fun measureLocalEntries(absolutePaths: List<String>): LocalEntriesSize {
    var files = 0
    var folders = 0
    var bytes = 0L
    for (path in absolutePaths) {
        for (entry in walkTree(File(path))) {
            if (entry.isDirectory) folders++ else { files++; bytes += entry.length() }
        }
    }
    return LocalEntriesSize(files, folders, bytes)
}

actual fun readLocalFileDetails(absolutePath: String): LocalFileDetails? {
    if (!File(absolutePath).exists()) return null
    val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(absolutePath, null)
    val created = (attributes?.get(NSFileCreationDate) as? NSDate)?.timeIntervalSince1970?.let { (it * 1000.0).toLong() }
    return LocalFileDetails(createdEpochMs = created?.takeIf { it > 0L }, widthPx = null, heightPx = null, durationMs = null)
}

actual fun composedAccents(text: String): String = NSString.create(string = text).precomposedStringWithCanonicalMapping
