@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package com.fileapex.io

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.io.IOException
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.posix.AT_FDCWD
import platform.posix.EEXIST
import platform.posix.EXDEV
import platform.posix.F_OK
import platform.posix.PATH_MAX
import platform.posix.R_OK
import platform.posix.W_OK
import platform.posix.S_IFDIR
import platform.posix.S_IFLNK
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.UTIME_OMIT
import platform.posix.access
import platform.posix.closedir
import platform.posix.errno
import platform.posix.getcwd
import platform.posix.lstat
import platform.posix.mkdir
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.realpath
import platform.posix.rename
import platform.posix.rmdir
import platform.posix.stat
import platform.posix.strerror
import platform.posix.timespec
import platform.posix.unlink
import platform.posix.utimensat

actual class File actual constructor(path: String) {
    internal val raw: String = normalize(path)

    actual constructor(parent: File, child: String) : this(join(parent.raw, child))
    actual constructor(parent: String, child: String) : this(join(parent, child))

    override fun equals(other: Any?): Boolean = other is File && other.raw == raw
    override fun hashCode(): Int = raw.hashCode()
    override fun toString(): String = raw

    private companion object {
        fun normalize(path: String): String {
            if (path.isEmpty()) return ""
            val collapsed = buildString {
                var previousSlash = false
                for (c in path) {
                    if (c == '/') {
                        if (!previousSlash) append(c)
                        previousSlash = true
                    } else {
                        append(c)
                        previousSlash = false
                    }
                }
            }
            return if (collapsed.length > 1 && collapsed.endsWith("/")) collapsed.dropLast(1) else collapsed
        }

        fun join(parent: String, child: String): String =
            if (parent.isEmpty()) "/" + child.trimStart('/') else normalize("$parent/$child")
    }
}

private fun posixFail(what: String, path: String): Nothing =
    throw IOException("$what failed (${strerror(errno)?.toKString()}): ${File(path).name}")

private inline fun <T> withStat(path: String, follow: Boolean = true, block: (stat) -> T): T? = memScoped {
    val info = alloc<stat>()
    val rc = if (follow) stat(path, info.ptr) else lstat(path, info.ptr)
    if (rc == 0) block(info) else null
}

private fun kindOf(path: String, follow: Boolean = true): UInt? = withStat(path, follow) { it.st_mode.toUInt() and S_IFMT.toUInt() }

actual val File.name: String get() = raw.substringAfterLast('/')
actual val File.path: String get() = raw
actual val File.parent: String? get() {
    val index = raw.lastIndexOf('/')
    return when {
        index < 0 -> null
        index == 0 -> if (raw.length > 1) "/" else null
        else -> raw.substring(0, index)
    }
}
actual val File.parentFile: File? get() = parent?.let { File(it) }
actual val File.isAbsolute: Boolean get() = raw.startsWith("/")
actual val File.absolutePath: String get() = if (isAbsolute) raw else join(currentDirectory(), raw)
actual val File.absoluteFile: File get() = File(absolutePath)

private fun join(parent: String, child: String): String = File(parent, child).raw

private fun currentDirectory(): String = memScoped {
    val buffer = allocArray<ByteVar>(PATH_MAX)
    getcwd(buffer, PATH_MAX.toULong())?.toKString() ?: "/"
}

actual val File.canonicalPath: String get() {
    var resolved = "/"
    for (segment in absolutePath.split('/')) {
        when (segment) {
            "", "." -> continue
            ".." -> resolved = File(resolved).parent ?: "/"
            else -> {
                val candidate = if (resolved == "/") "/$segment" else "$resolved/$segment"
                resolved = if (kindOf(candidate, follow = false) == S_IFLNK.toUInt()) realPathOrSelf(candidate) else candidate
            }
        }
    }
    return resolved
}

private fun realPathOrSelf(path: String): String = memScoped {
    val buffer = allocArray<ByteVar>(PATH_MAX)
    realpath(path, buffer)?.toKString() ?: path
}

actual val File.canonicalFile: File get() = File(canonicalPath)
actual val File.isHidden: Boolean get() = name.startsWith(".")
actual val File.isFile: Boolean get() = kindOf(raw) == S_IFREG.toUInt()
actual val File.isDirectory: Boolean get() = kindOf(raw) == S_IFDIR.toUInt()
actual val File.isSymbolicLink: Boolean get() = kindOf(raw, follow = false) == S_IFLNK.toUInt()

actual val File.usableSpace: Long get() {
    var probe: File? = absoluteFile
    while (probe != null && !probe.exists()) probe = probe.parentFile
    val target = probe?.raw ?: return 0L
    val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath(target, null)
    return (attributes?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: 0L
}

actual val File.extension: String get() = name.substringAfterLast('.', "")
actual val File.nameWithoutExtension: String get() = name.substringBeforeLast('.')

actual fun File.exists(): Boolean = access(raw, F_OK) == 0
actual fun File.canRead(): Boolean = access(raw, R_OK) == 0

actual fun File.canWrite(): Boolean = access(raw, W_OK) == 0
actual fun File.length(): Long = withStat(raw) { if ((it.st_mode.toUInt() and S_IFMT.toUInt()) == S_IFREG.toUInt()) it.st_size else 0L } ?: 0L
actual fun File.lastModified(): Long = withStat(raw) { it.st_mtimespec.tv_sec * 1000L + it.st_mtimespec.tv_nsec / 1_000_000L } ?: 0L

actual fun File.arrivedAt(): Long = maxOf(lastModified(), withStat(raw) { it.st_ctimespec.tv_sec * 1000L + it.st_ctimespec.tv_nsec / 1_000_000L } ?: 0L)

actual fun File.setLastModified(epochMs: Long): Boolean = memScoped {
    val times = allocArray<timespec>(2)
    times[0].tv_sec = 0
    times[0].tv_nsec = UTIME_OMIT.toLong()
    times[1].tv_sec = epochMs.floorDiv(1000L)
    times[1].tv_nsec = epochMs.mod(1000L) * 1_000_000L
    utimensat(AT_FDCWD, raw, times, 0) == 0
}

actual fun File.list(): Array<String>? {
    val dir = opendir(raw) ?: return null
    val names = ArrayList<String>()
    try {
        while (true) {
            val entry = readdir(dir) ?: break
            val name = entry.pointed.d_name.toKString()
            if (name != "." && name != "..") names += name
        }
    } finally {
        closedir(dir)
    }
    return names.toTypedArray()
}

actual fun File.listFiles(): Array<File>? = list()?.map { File(this, it) }?.toTypedArray()
actual fun File.listFiles(filter: (File) -> Boolean): Array<File>? = listFiles()?.filter(filter)?.toTypedArray()
actual fun File.resolve(relative: String): File = if (relative.startsWith("/")) File(relative) else File(this, relative)

actual fun File.delete(): Boolean = if (isDirectory) rmdir(raw) == 0 else unlink(raw) == 0

actual fun File.mkdirs(): Boolean {
    if (isDirectory) return false
    parentFile?.let { if (!it.isDirectory) it.mkdirs() }
    return mkdir(raw, 0b111_111_101u.toUShort()) == 0
}

actual fun File.renameTo(dest: File): Boolean = rename(raw, dest.raw) == 0

actual fun File.deleteIfExists() {
    if (kindOf(raw, follow = false) == null) return
    if (!(if (isDirectory) rmdir(raw) == 0 else unlink(raw) == 0)) posixFail("delete", raw)
}

actual fun moveFile(source: File, target: File, replaceExisting: Boolean, atomic: Boolean) {
    if (!replaceExisting && kindOf(target.raw, follow = false) != null) throw IOException("target exists: ${target.name}")
    if (rename(source.raw, target.raw) == 0) return
    if (errno != EXDEV || atomic) posixFail("move", source.raw)
    val staging = File(target.parentFile ?: File("."), ".${target.name}.moving")
    try {
        source.copyTo(staging)
        if (!staging.renameTo(target)) posixFail("move", target.raw)
    } catch (e: IOException) {
        staging.deleteIfExists()
        throw e
    }
    source.deleteIfExists()
}

actual fun File.isCanonicallyInside(root: File): Boolean {
    val path = canonicalPath
    val base = root.canonicalPath
    return path == base || path.startsWith(if (base.endsWith("/")) base else "$base/")
}

actual fun volumeOf(file: File): Any {
    var probe: File? = file.absoluteFile
    while (probe != null && !probe.exists()) probe = probe.parentFile
    return withStat(probe?.raw ?: "/") { it.st_dev.toLong() } ?: 0L
}

actual fun tempDirectory(): File = File((NSTemporaryDirectory()).trimEnd('/').ifEmpty { "/tmp" })

actual fun createTempFile(prefix: String, suffix: String): File {
    val directory = tempDirectory()
    repeat(100) {
        val candidate = File(directory, prefix + com.fileapex.security.crypto.secureRandomBytes(6).toHexString() + suffix)
        if (!candidate.exists()) {
            val handle = platform.posix.open(candidate.raw, platform.posix.O_WRONLY or platform.posix.O_CREAT or platform.posix.O_EXCL, 0b110_000_000)
            if (handle >= 0) {
                platform.posix.close(handle)
                return candidate
            }
            if (errno != EEXIST) posixFail("create", candidate.raw)
        }
    }
    throw IOException("could not create a temporary file")
}
