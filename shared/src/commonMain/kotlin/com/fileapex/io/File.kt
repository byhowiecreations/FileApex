package com.fileapex.io

/** A path on the local file system: `java.io.File` on the JVM and Android. */
expect class File {
    constructor(path: String)
    constructor(parent: File, child: String)
    constructor(parent: String, child: String)
}

expect val File.name: String
expect val File.path: String
expect val File.parent: String?
expect val File.parentFile: File?
expect val File.absolutePath: String
expect val File.absoluteFile: File
expect val File.canonicalPath: String
expect val File.canonicalFile: File
expect val File.isHidden: Boolean
expect val File.usableSpace: Long
expect val File.isFile: Boolean
expect val File.isAbsolute: Boolean
expect val File.isDirectory: Boolean
expect val File.extension: String
expect val File.nameWithoutExtension: String

expect fun File.exists(): Boolean
expect fun File.length(): Long
expect fun File.canRead(): Boolean
expect fun File.canWrite(): Boolean
expect fun File.list(): Array<String>?
expect fun File.lastModified(): Long
expect fun File.setLastModified(epochMs: Long): Boolean

/** When the file came to this device, as far as the system knows. Its [lastModified] can be much older, because a received file keeps its date. */
expect fun File.arrivedAt(): Long

expect fun File.delete(): Boolean
expect fun File.mkdirs(): Boolean
expect fun File.renameTo(dest: File): Boolean
expect fun File.listFiles(): Array<File>?
expect fun File.listFiles(filter: (File) -> Boolean): Array<File>?
expect fun File.resolve(relative: String): File

/** Removes the file or empty folder when it exists; a missing path is fine. Throws [kotlinx.io.IOException] when it cannot be removed. */
expect fun File.deleteIfExists()

/**
 * Moves [source] to [target]. Without [replaceExisting] an existing target makes it throw. With [atomic] the move is one
 * step or throws when the file system cannot do that.
 */
expect fun moveFile(source: File, target: File, replaceExisting: Boolean, atomic: Boolean)

expect val File.isSymbolicLink: Boolean

/** True when this path, with `..` and symbolic links resolved, is [root] or inside it. Compares whole path segments. */
expect fun File.isCanonicallyInside(root: File): Boolean

/** An identity for the volume holding [file]; two files on one volume give equal values. */
expect fun volumeOf(file: File): Any

expect fun createTempFile(prefix: String, suffix: String): File

expect fun tempDirectory(): File
