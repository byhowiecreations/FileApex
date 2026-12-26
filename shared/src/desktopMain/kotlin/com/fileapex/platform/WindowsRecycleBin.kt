package com.fileapex.platform

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

/**
 * Finds what was just recycled and puts it back. Windows keeps each item as `$Rxxxxxx`, next to a small `$Ixxxxxx` that
 * holds the place it came from. Only entries that were not there before count, so an older item of the same name, or
 * one Windows deleted because the bin could not take it, is never mistaken for it.
 */
internal class WindowsRecycleBin(private val binOf: (File) -> File? = ::binOfDrive) {
    fun prepare(absolutePaths: List<String>): () -> TrashUndo? {
        val items = absolutePaths.map(::File).filter { it.exists() }.associateBy { keyOf(it.path) }
        val bins = items.values.mapNotNull(binOf).distinct()
        val before = bins.flatMap(::indexFiles).toSet()
        return {
            val found = (bins.flatMap(::indexFiles) - before).mapNotNull { index ->
                val original = originalPath(index)?.let { items[keyOf(it)] }
                val data = File(index.parentFile, DATA + index.name.removePrefix(INDEX))
                if (original == null || !data.exists()) null else Entry(index, data, original)
            }
            if (items.isNotEmpty() && found.map { it.original }.toSet().size == items.size) TrashUndo { found.forEach(::putBack) } else null
        }
    }

    private class Entry(val index: File, val data: File, val original: File)

    private fun putBack(entry: Entry) {
        val folder = entry.original.parentFile ?: return
        folder.mkdirs()
        Files.move(entry.data.toPath(), File(UniqueFileNames.resolveInDirectory(folder.path, entry.original.name)).toPath())
        entry.index.delete()
    }

    /** One folder per user of the computer; those of others cannot be read. */
    private fun indexFiles(bin: File): List<File> =
        bin.listFiles().orEmpty().flatMap { user -> user.listFiles { file -> file.name.startsWith(INDEX) }.orEmpty().toList() }

    private fun originalPath(index: File): String? = try {
        val bytes = ByteBuffer.wrap(index.inputStream().use { it.readNBytes(LARGEST_INDEX) }).order(ByteOrder.LITTLE_ENDIAN)
        // Version 2 is Windows 10 and later and says how long the path is; version 1 always has room for 260 letters.
        val start = if (bytes.getLong(0) == 2L) 28 else 24
        val letters = if (start == 28) bytes.getInt(24) else 260
        if (letters !in 1..(bytes.limit() - start) / 2) null
        else String(bytes.array(), start, letters * 2, Charsets.UTF_16LE).substringBefore('\u0000')
    } catch (_: IOException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    private fun keyOf(path: String) = path.replace('\\', '/').trimEnd('/').lowercase()

    private companion object {
        const val INDEX = "\$I"
        const val DATA = "\$R"
        const val LARGEST_INDEX = 128 * 1024
    }
}

private fun binOfDrive(file: File): File? = file.toPath().toAbsolutePath().root?.let { File(it.toFile(), "\$Recycle.Bin") }
