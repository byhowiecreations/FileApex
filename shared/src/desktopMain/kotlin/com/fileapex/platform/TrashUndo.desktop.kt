package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

actual fun prepareTrashUndo(absolutePaths: List<String>): () -> TrashUndo? =
    if (DesktopPlatformPaths.isWindows()) WindowsRecycleBin().prepare(absolutePaths) else SystemTrashUndo().prepare(absolutePaths)

/**
 * The system trash does not say where it put an item, and may give it another name. A move inside one drive keeps the
 * file's identity, so the item is found by that. Windows has its own way, see [WindowsRecycleBin].
 */
internal class SystemTrashUndo(private val trashFolders: (File) -> List<File> = SystemTrashFolders::forFile) {
    fun prepare(absolutePaths: List<String>): () -> TrashUndo? {
        val items = absolutePaths.map(::File).filter { it.exists() }
        val origins = items.mapNotNull { file -> identityOf(file)?.let { it to file } }.toMap()
        if (origins.isEmpty() || origins.size != items.size) return { null }
        val folders = items.flatMap(trashFolders).distinct()
        return {
            val found = folders.flatMap { it.listFiles().orEmpty().toList() }
                .mapNotNull { trashed -> identityOf(trashed)?.let(origins::get)?.let { trashed to it } }
            if (found.size == origins.size) TrashUndo { putBack(found) } else null
        }
    }

    private fun putBack(found: List<Pair<File, File>>) {
        for ((trashed, original) in found) {
            val folder = original.parentFile ?: continue
            folder.mkdirs()
            Files.move(trashed.toPath(), File(UniqueFileNames.resolveInDirectory(folder.path, original.name)).toPath())
            // Linux keeps a note beside the trash folder; without its file it would show as a broken entry.
            File(trashed.parentFile.resolveSibling("info"), trashed.name + ".trashinfo").delete()
        }
    }

    private fun identityOf(file: File): Any? = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey()
    } catch (_: IOException) {
        null
    }
}

internal object SystemTrashFolders {
    fun forFile(file: File): List<File> = cancellableCatching("SystemTrashFolders forFile") {
        val home = File(System.getProperty("user.home"))
        val uid = Files.getAttribute(home.toPath(), "unix:uid") as Int
        of(driveRootOf(file), home, mac = !DesktopPlatformPaths.isLinux(), uid = uid)
    }.getOrDefault(emptyList())

    fun of(driveRoot: File, home: File, mac: Boolean, uid: Int): List<File> {
        if (mac) return listOf(if (driveRoot.path.startsWith("/Volumes/")) File(driveRoot, ".Trashes/$uid") else File(home, ".Trash"))
        val data = System.getenv("XDG_DATA_HOME")?.takeIf { it.startsWith("/") }?.let(::File) ?: File(home, ".local/share")
        return listOf(File(data, "Trash/files"), File(driveRoot, ".Trash-$uid/files"), File(driveRoot, ".Trash/$uid/files"))
    }

    private fun driveRootOf(file: File): File {
        val store = Files.getFileStore(file.toPath())
        var root = file.absoluteFile.parentFile ?: file.absoluteFile
        while (true) {
            val parent = root.parentFile ?: return root
            if (Files.getFileStore(parent.toPath()) != store) return root
            root = parent
        }
    }
}
