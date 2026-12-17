package com.fileapex.platform

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermissions

/**
 * The app folder that holds copies of promised files (Photos, Mail) dropped into Drop Files, one sub-folder per drop.
 * These are the person's files in transit, kept plain for the file manager to take, and they live only as long as
 * their item. Only paths inside [root] are ever deleted, and links are removed without following them.
 * Every call reads or writes the disk: never on the UI thread.
 */
class DesktopDropHolding(val root: File) {
    private val rootPath: Path = root.toPath().toAbsolutePath().normalize()

    fun owns(path: String): Boolean {
        val target = File(path).toPath().toAbsolutePath().normalize()
        return target != rootPath && target.startsWith(rootPath)
    }

    /** Deletes the holding copy at [path] and its drop folder once that is empty. Does nothing outside [root]. */
    fun release(path: String) {
        if (!owns(path)) return
        val target = File(path).toPath().toAbsolutePath().normalize()
        deleteTree(target)
        val dropFolder = rootPath.resolve(rootPath.relativize(target).getName(0))
        if (dropFolder != target && Files.isDirectory(dropFolder, LinkOption.NOFOLLOW_LINKS)) {
            Files.newDirectoryStream(dropFolder).use { entries -> if (!entries.iterator().hasNext()) Files.deleteIfExists(dropFolder) }
        }
    }

    /** Empties the folder (left from an earlier run or a crash) and makes sure it exists, private to this user. */
    fun clearAll() {
        if (Files.isDirectory(rootPath, LinkOption.NOFOLLOW_LINKS)) {
            Files.newDirectoryStream(rootPath).use { entries -> entries.forEach(::deleteTree) }
        } else {
            Files.createDirectories(rootPath)
        }
        if (!DesktopPlatformPaths.isWindows()) Files.setPosixFilePermissions(rootPath, PosixFilePermissions.fromString("rwx------"))
    }

    private fun deleteTree(start: Path) {
        if (!Files.exists(start, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(start, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    companion object {
        val app: DesktopDropHolding by lazy { DesktopDropHolding(File(DesktopPlatformPaths.applicationSupportDirectory(), "drop-files-holding")) }
    }
}
