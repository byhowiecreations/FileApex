package com.fileapex.io

import kotlin.io.extension as kotlinExtension
import kotlin.io.nameWithoutExtension as kotlinNameWithoutExtension
import kotlin.io.resolve as kotlinResolve

actual typealias File = java.io.File

actual val File.name: String get() = name
actual val File.path: String get() = path
actual val File.parent: String? get() = parent
actual val File.parentFile: File? get() = parentFile
actual val File.absolutePath: String get() = absolutePath
actual val File.absoluteFile: File get() = absoluteFile
actual val File.canonicalPath: String get() = canonicalPath
actual val File.canonicalFile: File get() = canonicalFile
actual val File.isHidden: Boolean get() = isHidden
actual val File.usableSpace: Long get() = usableSpace
actual val File.isFile: Boolean get() = isFile
actual val File.isAbsolute: Boolean get() = isAbsolute
actual val File.isDirectory: Boolean get() = isDirectory
actual val File.extension: String get() = kotlinExtension
actual val File.nameWithoutExtension: String get() = kotlinNameWithoutExtension

actual fun File.exists(): Boolean = exists()
actual fun File.length(): Long = length()
actual fun File.canRead(): Boolean = canRead()

actual fun File.canWrite(): Boolean = canWrite()
actual fun File.list(): Array<String>? = list()
actual fun File.lastModified(): Long = lastModified()
actual fun File.setLastModified(epochMs: Long): Boolean = setLastModified(epochMs)
actual fun File.arrivedAt(): Long = maxOf(lastModified(), statusChangedAt(toPath()))

/** Windows has no such time; there it is when the file was made in its folder. 0 when it cannot be read. */
private fun statusChangedAt(path: java.nio.file.Path): Long = try {
    val time = if ("unix" in path.fileSystem.supportedFileAttributeViews()) {
        java.nio.file.Files.getAttribute(path, "unix:ctime") as java.nio.file.attribute.FileTime
    } else {
        java.nio.file.Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java).creationTime()
    }
    time.toMillis()
} catch (_: java.io.IOException) {
    0L
}
actual fun File.delete(): Boolean = delete()
actual fun File.mkdirs(): Boolean = mkdirs()
actual fun File.renameTo(dest: File): Boolean = renameTo(dest)
actual fun File.listFiles(): Array<File>? = listFiles()
actual fun File.listFiles(filter: (File) -> Boolean): Array<File>? = listFiles { f -> filter(f) }
actual fun File.resolve(relative: String): File = kotlinResolve(relative)

actual fun File.deleteIfExists() {
    java.nio.file.Files.deleteIfExists(toPath())
}

actual fun moveFile(source: File, target: File, replaceExisting: Boolean, atomic: Boolean) {
    val options = buildList<java.nio.file.CopyOption> {
        if (replaceExisting) add(java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        if (atomic) add(java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
    java.nio.file.Files.move(source.toPath(), target.toPath(), *options.toTypedArray())
}

actual val File.isSymbolicLink: Boolean get() = java.nio.file.Files.isSymbolicLink(toPath())

actual fun File.isCanonicallyInside(root: File): Boolean = resolveOnDisk(this).startsWith(resolveOnDisk(root))

/**
 * The real location of [file] with every link followed, also for a file that does not exist yet (the nearest existing
 * parent is resolved and the rest appended). A link that leads nowhere fails instead of being treated as missing.
 * Windows does not resolve directory links in `File.canonicalFile`, `toRealPath` does on every platform.
 */
private fun resolveOnDisk(file: File): java.nio.file.Path {
    val noFollow = java.nio.file.LinkOption.NOFOLLOW_LINKS
    var existing = file.absoluteFile.toPath().normalize()
    var rest = java.nio.file.Paths.get("")
    while (!java.nio.file.Files.exists(existing, noFollow)) {
        val parent = existing.parent ?: break
        rest = existing.fileName.resolve(rest)
        existing = parent
    }
    return existing.toRealPath().resolve(rest).normalize()
}

actual fun volumeOf(file: File): Any = java.nio.file.Files.getFileStore(file.toPath())

actual fun createTempFile(prefix: String, suffix: String): File = File.createTempFile(prefix, suffix)

actual fun tempDirectory(): File = File(System.getProperty("java.io.tmpdir") ?: ".")
