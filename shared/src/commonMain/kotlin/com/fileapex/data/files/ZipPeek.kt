package com.fileapex.data.files

import com.fileapex.io.RandomAccessFile
import com.fileapex.network.SocketFileStreamer
import com.fileapex.platform.ArchiveRefusedException
import com.fileapex.platform.EntryInflater
import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.ZipExtractLimits
import com.fileapex.platform.isValidEntryName
import com.fileapex.util.randomUuidString
import kotlinx.io.IOException

/** One file or folder in an archive. [locked] files are encrypted and can only be seen. */
data class ZipItem(
    val path: String,
    val isFolder: Boolean,
    val sizeBytes: Long = 0,
    val compressedBytes: Long = 0,
    val locked: Boolean = false,
    internal val method: Int = 0,
    internal val crc: Long = 0,
    internal val headerOffset: Long = 0
) {
    val name: String get() = path.substringAfterLast('/')
}

/** Shows what is in a zip and takes out single files, reading only the list at its end and the file asked for. */
object ZipPeek {
    private const val LOCAL_HEADER = 0x04034b50L
    private const val CENTRAL_HEADER = 0x02014b50L
    private const val END = 0x06054b50L
    private const val END_64 = 0x06064b50L
    private const val END_64_LOCATOR = 0x07064b50L
    private const val END_BYTES = 22
    private const val LONGEST_COMMENT = 65_535
    private const val LOCATOR_BYTES = 20
    private const val UNSET_16 = 0xFFFF
    private const val UNSET_32 = 0xFFFFFFFFL
    private const val EXTRA_64 = 1
    private const val STORED = 0
    private const val DEFLATED = 8
    private const val MOST_ENTRIES = 200_000L
    private const val LARGEST_LIST = 48L * 1024 * 1024
    private const val OUTPUT_BYTES = 64 * 1024

    suspend fun list(source: ZipSource): List<ZipItem> {
        val end = findDirectory(source)
        if (end.count > MOST_ENTRIES || end.size > LARGEST_LIST) throw refused("too many entries")
        if (end.offset < 0 || end.size < 0 || end.offset + end.size > source.sizeBytes) throw refused("archive is damaged")
        val bytes = source.read(end.offset, end.size.toInt())
        val items = ArrayList<ZipItem>()
        var at = 0
        for (index in 0 until end.count) {
            if (at + 46 > bytes.size || bytes.u32(at) != CENTRAL_HEADER) throw refused("archive is damaged")
            val nameEnd = at + 46 + bytes.u16(at + 28)
            val extraEnd = nameEnd + bytes.u16(at + 30)
            if (extraEnd > bytes.size) throw refused("archive is damaged")
            itemAt(bytes, at, nameEnd, extraEnd)?.let { items += it }
            at = extraEnd + bytes.u16(at + 32)
        }
        return items
    }

    /** What lies directly in [folder] (blank for the top), folders first. Many archives name folders only through their files. */
    fun childrenOf(items: List<ZipItem>, folder: String): List<ZipItem> {
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val children = LinkedHashMap<String, ZipItem>()
        for (item in items) {
            if (!item.path.startsWith(prefix) || item.path.length == prefix.length) continue
            val path = prefix + item.path.substring(prefix.length).substringBefore('/')
            val isFolder = item.isFolder || path != item.path
            if (path !in children) children[path] = if (isFolder) ZipItem(path, isFolder = true) else item
        }
        return children.values.sortedWith(compareByDescending<ZipItem> { it.isFolder }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    /** Unpacks [item] into [folder] under a free name and returns its path. The file appears only when it is whole. */
    internal suspend fun takeOut(
        source: ZipSource,
        item: ZipItem,
        folder: String,
        limits: ZipExtractLimits = ZipExtractLimits(),
        onProgress: (Long) -> Unit = {}
    ): String {
        if (item.isFolder || !isValidEntryName(item.name)) throw refused("not a file")
        if (item.locked) throw refused("encrypted entries are not supported")
        if (item.method != STORED && item.method != DEFLATED) throw refused("unsupported compression")
        if (item.sizeBytes > limits.maxEntryBytes) throw refused("entry too large")
        val target = UniqueFileNames.resolveInDirectory(folder, item.name)
        if (!SocketFileStreamer.hasRoomFor(target, item.sizeBytes)) throw refused("archive too large for the free space or the limit")

        val header = source.read(item.headerOffset, 30)
        if (header.u32(0) != LOCAL_HEADER) throw refused("archive is damaged")
        val dataOffset = item.headerOffset + 30 + header.u16(26) + header.u16(28)
        if (dataOffset + item.compressedBytes > source.sizeBytes) throw refused("archive is truncated")

        val part = SocketFileStreamer.partPathFor(target, randomUuidString())
        var whole = false
        try {
            RandomAccessFile(part, "rw").use { file ->
                val writer = EntryWriter(file, item, limits, onProgress)
                if (item.method == STORED) {
                    source.stream(dataOffset, item.compressedBytes) { chunk, count -> writer.write(chunk, count, count) }
                } else {
                    unpack(source, dataOffset, item, writer)
                }
                writer.finish()
            }
            return SocketFileStreamer.finalizePart(part, target).also { whole = true }
        } finally {
            if (!whole) SocketFileStreamer.deleteQuietly(part)
        }
    }

    private suspend fun unpack(source: ZipSource, offset: Long, item: ZipItem, writer: EntryWriter) {
        val output = ByteArray(OUTPUT_BYTES)
        EntryInflater().use { inflater ->
            source.stream(offset, item.compressedBytes) { chunk, count ->
                var at = 0
                while (!inflater.finished) {
                    val produced = inflater.inflate(chunk, at, count - at, output)
                    at += inflater.consumed
                    if (produced > 0) writer.write(output, produced, inflater.consumed)
                    else writer.used(inflater.consumed)
                    if (produced == 0 && inflater.consumed == 0) break
                }
            }
            if (!inflater.finished) throw refused("entry is damaged")
        }
    }

    /** Counts what is really written, because the sizes in a header are chosen by whoever made the archive. */
    private class EntryWriter(
        private val file: RandomAccessFile,
        private val item: ZipItem,
        private val limits: ZipExtractLimits,
        private val onProgress: (Long) -> Unit
    ) {
        private var written = 0L
        private var read = 0L
        private val crc = Crc32()

        fun used(compressed: Int) {
            read += compressed
        }

        fun write(bytes: ByteArray, count: Int, compressed: Int) {
            used(compressed)
            written += count
            if (written > item.sizeBytes) throw refused("entry is larger than it says")
            if (written > limits.ratioCheckFromBytes && written / read.coerceAtLeast(1L) > limits.maxRatio) throw refused("compression ratio too high")
            crc.update(bytes, count)
            file.write(bytes, 0, count)
            onProgress(written)
        }

        fun finish() {
            if (written != item.sizeBytes || crc.value != item.crc) throw refused("entry checksum does not match")
        }
    }

    private class Directory(val count: Long, val size: Long, val offset: Long)

    private suspend fun findDirectory(source: ZipSource): Directory {
        val tailLength = minOf(source.sizeBytes, (END_BYTES + LONGEST_COMMENT + LOCATOR_BYTES).toLong()).toInt()
        if (tailLength < END_BYTES) throw refused("not a zip archive")
        val tail = source.read(source.sizeBytes - tailLength, tailLength)
        var at = tailLength - END_BYTES
        while (at >= 0 && !(tail.u32(at) == END && at + END_BYTES + tail.u16(at + 20) <= tailLength)) at--
        if (at < 0) throw refused("not a zip archive")
        val count = tail.u16(at + 10)
        val size = tail.u32(at + 12)
        val offset = tail.u32(at + 16)
        if (count != UNSET_16 && size != UNSET_32 && offset != UNSET_32) return Directory(count.toLong(), size, offset)
        val locator = at - LOCATOR_BYTES
        if (locator < 0 || tail.u32(locator) != END_64_LOCATOR) return Directory(count.toLong(), size, offset)
        val large = source.read(tail.u64(locator + 8), 56)
        if (large.u32(0) != END_64) throw refused("archive is damaged")
        return Directory(large.u64(32), large.u64(40), large.u64(48))
    }

    /** Null for a name that would leave the folder it is unpacked into. */
    private fun itemAt(bytes: ByteArray, at: Int, nameEnd: Int, extraEnd: Int): ZipItem? {
        val name = bytes.decodeToString(at + 46, nameEnd).replace('\\', '/')
        val parts = name.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty() || name.startsWith("/") || '\u0000' in name || parts.any { it == ".." || it == "." }) return null
        var size = bytes.u32(at + 24)
        var compressed = bytes.u32(at + 20)
        var offset = bytes.u32(at + 42)
        val large = extra64(bytes, nameEnd, extraEnd)
        if (large != null) {
            var next = large.first
            fun take(): Long {
                if (next + 8 > large.second) throw refused("archive is damaged")
                return bytes.u64(next).also { next += 8 }
            }
            if (size == UNSET_32) size = take()
            if (compressed == UNSET_32) compressed = take()
            if (offset == UNSET_32) offset = take()
        }
        if (size < 0 || compressed < 0 || offset < 0) throw refused("archive is damaged")
        return ZipItem(
            path = parts.joinToString("/"),
            isFolder = name.endsWith("/"),
            sizeBytes = size,
            compressedBytes = compressed,
            locked = bytes.u16(at + 8) and 1 != 0,
            method = bytes.u16(at + 10),
            crc = bytes.u32(at + 16),
            headerOffset = offset
        )
    }

    /** Start and end of the block that holds the sizes too large for the old fields. */
    private fun extra64(bytes: ByteArray, from: Int, until: Int): Pair<Int, Int>? {
        var at = from
        while (at + 4 <= until) {
            val end = at + 4 + bytes.u16(at + 2)
            if (bytes.u16(at) == EXTRA_64) return (at + 4) to minOf(end, until)
            at = end
        }
        return null
    }

    private suspend fun ZipSource.read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset + length > sizeBytes) throw refused("archive is truncated")
        val bytes = ByteArray(length)
        var at = 0
        stream(offset, length.toLong()) { chunk, count ->
            if (at + count > length) throw IOException("more bytes than asked for")
            chunk.copyInto(bytes, at, 0, count)
            at += count
        }
        return bytes
    }

    private fun refused(reason: String) = ArchiveRefusedException(reason)
    private fun ByteArray.u16(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
    private fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
    private fun ByteArray.u64(at: Int): Long = u32(at) or (u32(at + 4) shl 32)
}

private class Crc32 {
    private var state = -1
    val value: Long get() = state.inv().toLong() and 0xFFFFFFFFL

    fun update(bytes: ByteArray, count: Int) {
        var crc = state
        for (index in 0 until count) crc = TABLE[(crc xor bytes[index].toInt()) and 0xFF] xor (crc ushr 8)
        state = crc
    }

    private companion object {
        const val POLYNOMIAL = 0xEDB88320.toInt()
        val TABLE = IntArray(256) { start ->
            (0 until 8).fold(start) { crc, _ -> if (crc and 1 != 0) (crc ushr 1) xor POLYNOMIAL else crc ushr 1 }
        }
    }
}
