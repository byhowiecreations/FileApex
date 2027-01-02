@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.isFile
import com.fileapex.io.isSymbolicLink
import com.fileapex.io.lastModified
import com.fileapex.io.mkdirs
import com.fileapex.io.name
import com.fileapex.io.openSource
import com.fileapex.io.openSink
import com.fileapex.io.parentFile
import com.fileapex.io.path
import com.fileapex.io.renameTo
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.io.IOException
import kotlinx.io.Sink
import platform.posix.FILE
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseeko
import platform.posix.ftello
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.crc32
import platform.zlib.deflate
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion

private const val BUFFER_BYTES = 64 * 1024
private const val RAW_DEFLATE_WINDOW = -15
private const val LOCAL_HEADER = 0x04034b50
private const val CENTRAL_HEADER = 0x02014b50
private const val END_OF_DIRECTORY = 0x06054b50
private const val DATA_DESCRIPTOR = 0x08074b50
private const val FLAG_ENCRYPTED = 0x1
private const val FLAG_DATA_DESCRIPTOR_AND_UTF8 = 0x0808
private const val METHOD_STORED = 0
private const val METHOD_DEFLATED = 8
private const val MAX_END_RECORD_SEARCH = 65_535 + 22
private const val UNSET_32 = -1L and 0xFFFFFFFFL

private fun refused(reason: String) = ArchiveRefusedException(reason)

private fun ByteArray.u16(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)

private fun ByteArray.put16(at: Int, value: Int) {
    this[at] = value.toByte()
    this[at + 1] = (value shr 8).toByte()
}

private fun ByteArray.put32(at: Int, value: Long) {
    put16(at, (value and 0xFFFF).toInt())
    put16(at + 2, ((value shr 16) and 0xFFFF).toInt())
}

private class RandomAccessArchive(path: String) : AutoCloseable {
    private val handle: CPointerFile = fopen(path, "rb") ?: throw IOException("cannot open archive")
    val size: Long

    init {
        if (fseeko(handle, 0, SEEK_END) != 0) {
            fclose(handle)
            throw IOException("cannot read archive")
        }
        size = ftello(handle)
    }

    fun seek(offset: Long) {
        if (offset < 0 || offset > size || fseeko(handle, offset, SEEK_SET) != 0) throw refused("archive is damaged")
    }

    /** Fills up to [count] bytes of [into] from the current position; returns how many arrived. */
    fun read(into: ByteArray, count: Int): Int =
        into.usePinned { fread(it.addressOf(0), 1.convert(), count.convert(), handle).toInt() }

    fun readExactly(offset: Long, length: Int): ByteArray {
        seek(offset)
        val bytes = ByteArray(length)
        if (length > 0 && read(bytes, length) != length) throw refused("archive is truncated")
        return bytes
    }

    override fun close() {
        fclose(handle)
    }
}

private typealias CPointerFile = kotlinx.cinterop.CPointer<FILE>

private class Crc {
    var value = 0L
        private set

    fun update(bytes: ByteArray, offset: Int, length: Int) {
        if (length == 0) return
        value = bytes.usePinned { crc32(value.convert(), it.addressOf(offset).reinterpret<UByteVar>(), length.convert()) }.toLong()
    }
}

private class RawInflater : AutoCloseable {
    private val stream = nativeHeap.alloc<z_stream>()
    var consumed = 0
        private set
    var produced = 0
        private set

    init {
        stream.zalloc = null
        stream.zfree = null
        stream.opaque = null
        stream.next_in = null
        stream.avail_in = 0u
        if (inflateInit2_(stream.ptr, RAW_DEFLATE_WINDOW, zlibVersion()?.toKString(), sizeOf<z_stream>().convert()) != Z_OK) {
            nativeHeap.free(stream.rawPtr)
            throw IOException("inflate unavailable")
        }
    }

    /** Returns the zlib status after one pass over [input] from [offset] for [length] bytes into [output]. */
    fun run(input: ByteArray, offset: Int, length: Int, output: ByteArray): Int =
        input.usePinned { source ->
            output.usePinned { target ->
                stream.next_in = source.addressOf(offset).reinterpret<UByteVar>()
                stream.avail_in = length.convert()
                stream.next_out = target.addressOf(0).reinterpret<UByteVar>()
                stream.avail_out = output.size.convert()
                val status = inflate(stream.ptr, Z_NO_FLUSH)
                consumed = length - stream.avail_in.toInt()
                produced = output.size - stream.avail_out.toInt()
                status
            }
        }

    override fun close() {
        inflateEnd(stream.ptr)
        nativeHeap.free(stream.rawPtr)
    }
}

internal actual class EntryInflater : AutoCloseable {
    private val inflater = RawInflater()
    private var ended = false
    actual val finished: Boolean get() = ended
    actual val consumed: Int get() = inflater.consumed

    actual fun inflate(input: ByteArray, offset: Int, length: Int, output: ByteArray): Int {
        val status = inflater.run(input, offset, length, output)
        if (status != Z_OK && status != Z_STREAM_END && status != Z_BUF_ERROR) throw refused("entry is damaged")
        ended = status == Z_STREAM_END
        return inflater.produced
    }

    actual override fun close() = inflater.close()
}

private class RawDeflater : AutoCloseable {
    private val stream = nativeHeap.alloc<z_stream>()

    init {
        stream.zalloc = null
        stream.zfree = null
        stream.opaque = null
        stream.next_in = null
        stream.avail_in = 0u
        if (deflateInit2_(stream.ptr, 6, Z_DEFLATED, RAW_DEFLATE_WINDOW, 8, Z_DEFAULT_STRATEGY, zlibVersion()?.toKString(), sizeOf<z_stream>().convert()) != Z_OK) {
            nativeHeap.free(stream.rawPtr)
            throw IOException("deflate unavailable")
        }
    }

    /** Compresses [length] bytes of [input] into [sink], all of it, and finishes the stream when [finish]. Returns the compressed byte count. */
    fun feed(input: ByteArray, length: Int, finish: Boolean, scratch: ByteArray, sink: Sink): Long {
        var written = 0L
        input.usePinned { source ->
            scratch.usePinned { target ->
                stream.next_in = source.addressOf(0).reinterpret<UByteVar>()
                stream.avail_in = length.convert()
                while (true) {
                    stream.next_out = target.addressOf(0).reinterpret<UByteVar>()
                    stream.avail_out = scratch.size.convert()
                    val status = deflate(stream.ptr, if (finish) Z_FINISH else Z_NO_FLUSH)
                    if (status != Z_OK && status != Z_STREAM_END && status != Z_BUF_ERROR) throw IOException("deflate failed")
                    val produced = scratch.size - stream.avail_out.toInt()
                    if (produced > 0) {
                        sink.write(scratch, 0, produced)
                        written += produced
                    }
                    if (status == Z_STREAM_END) break
                    if (!finish && stream.avail_in == 0u && stream.avail_out != 0u) break
                }
            }
        }
        return written
    }

    override fun close() {
        deflateEnd(stream.ptr)
        nativeHeap.free(stream.rawPtr)
    }
}

private class CentralEntry(
    val name: String,
    val method: Int,
    val flags: Int,
    val crc: Long,
    val compressedSize: Long,
    val localOffset: Long,
)

private fun readDirectory(archive: RandomAccessArchive, limits: ZipExtractLimits): List<CentralEntry> {
    val tailLength = minOf(archive.size, MAX_END_RECORD_SEARCH.toLong()).toInt()
    if (tailLength < 22) throw refused("not a zip archive")
    val tailStart = archive.size - tailLength
    val tail = archive.readExactly(tailStart, tailLength)
    var end = tailLength - 22
    while (end >= 0 && tail.u32(end) != END_OF_DIRECTORY.toLong()) end--
    if (end < 0) throw refused("not a zip archive")
    val count = tail.u16(end + 10)
    val directorySize = tail.u32(end + 12)
    val directoryOffset = tail.u32(end + 16)
    if (count == 0xFFFF || directorySize == UNSET_32 || directoryOffset == UNSET_32) throw refused("zip64 archives are not supported")
    if (count > limits.maxEntries) throw refused("too many entries")
    if (directoryOffset + directorySize > tailStart + end) throw refused("archive is damaged")
    val directory = archive.readExactly(directoryOffset, directorySize.toInt())
    val entries = ArrayList<CentralEntry>(count)
    var at = 0
    repeat(count) {
        if (at + 46 > directory.size || directory.u32(at) != CENTRAL_HEADER.toLong()) throw refused("archive is damaged")
        val nameLength = directory.u16(at + 28)
        val extraLength = directory.u16(at + 30)
        val commentLength = directory.u16(at + 32)
        if (at + 46 + nameLength > directory.size) throw refused("archive is damaged")
        val compressedSize = directory.u32(at + 20)
        val uncompressedSize = directory.u32(at + 24)
        val localOffset = directory.u32(at + 42)
        if (compressedSize == UNSET_32 || uncompressedSize == UNSET_32 || localOffset == UNSET_32) throw refused("zip64 archives are not supported")
        entries += CentralEntry(
            name = directory.decodeToString(at + 46, at + 46 + nameLength),
            method = directory.u16(at + 10),
            flags = directory.u16(at + 8),
            crc = directory.u32(at + 16),
            compressedSize = compressedSize,
            localOffset = localOffset,
        )
        at += 46 + nameLength + extraLength + commentLength
    }
    return entries
}

private fun entryTarget(destination: File, name: String): Pair<File, Boolean> {
    val isFolder = name.endsWith("/")
    val parts = name.split('/').filter { it.isNotEmpty() }
    if (name.startsWith("/") || '\\' in name || '\u0000' in name || parts.any { it == ".." || it == "." }) throw refused("entry escapes destination")
    val safeParts = parts.map { storableEntryName(it, destination.path) }
    return (if (safeParts.isEmpty()) destination else File(destination, safeParts.joinToString("/"))) to isFolder
}

private fun createUniqueFolder(parent: File, baseName: String): File {
    var index = 1
    while (true) {
        val candidate = File(parent, if (index == 1) baseName else "$baseName ($index)")
        if (!candidate.exists()) {
            if (!candidate.mkdirs()) throw IOException("cannot create extraction folder")
            return candidate
        }
        index++
    }
}

/**
 * Extracts [zipFile] into a new folder next to it and returns that folder. An existing folder of the same name is
 * never touched: the new one gets a " (2)", " (3)" suffix. If the archive is refused or extraction fails, the
 * folder this call created is removed. Sizes are counted on the bytes written, never on the sizes in the headers.
 */
internal fun extractZipSafely(zipFile: File, limits: ZipExtractLimits, availableBytes: Long): String {
    val parent = zipFile.parentFile ?: throw IOException("archive has no parent folder")
    val baseName = zipFile.path.substringAfterLast('/').substringBeforeLast('.')
    val destination = createUniqueFolder(parent, baseName)
    var completed = false
    try {
        val freeSpaceCap = (availableBytes - ZipExtractLimits.FREE_SPACE_RESERVE_BYTES).coerceAtLeast(0L)
        RandomAccessArchive(zipFile.path).use { archive ->
            extractEntries(archive, destination, limits, minOf(limits.maxTotalBytes, freeSpaceCap))
        }
        completed = true
    } finally {
        if (!completed) deleteTree(destination.path)
    }
    return destination.path
}

private fun extractEntries(archive: RandomAccessArchive, destination: File, limits: ZipExtractLimits, totalCap: Long) {
    val entries = readDirectory(archive, limits)
    val reserved = HashSet<String>()
    var totalBytes = 0L
    val input = ByteArray(BUFFER_BYTES)
    val output = ByteArray(BUFFER_BYTES)
    for (entry in entries) {
        val (rawTarget, isFolder) = entryTarget(destination, entry.name)
        if (isFolder) {
            rawTarget.mkdirs()
            continue
        }
        val parentDir = rawTarget.parentFile ?: destination
        val target = File(UniqueFileNames.resolveInDirectory(parentDir.path, rawTarget.name, reserved, caseInsensitive = true).also { reserved += it })
        if (entry.flags and FLAG_ENCRYPTED != 0) throw refused("encrypted entries are not supported")
        if (entry.method != METHOD_STORED && entry.method != METHOD_DEFLATED) throw refused("unsupported compression")
        target.parentFile?.mkdirs()
        val header = archive.readExactly(entry.localOffset, 30)
        if (header.u32(0) != LOCAL_HEADER.toLong()) throw refused("archive is damaged")
        val dataOffset = entry.localOffset + 30 + header.u16(26) + header.u16(28)
        if (dataOffset + entry.compressedSize > archive.size) throw refused("archive is truncated")
        archive.seek(dataOffset)
        val crc = Crc()
        var entryBytes = 0L
        var compressedRead = 0L
        fun accept(count: Int) {
            entryBytes += count
            totalBytes += count
            if (entryBytes > limits.maxEntryBytes) throw refused("entry too large")
            if (totalBytes > totalCap) throw refused("archive too large for the free space or the limit")
            if (entryBytes > limits.ratioCheckFromBytes && entryBytes / compressedRead.coerceAtLeast(1L) > limits.maxRatio) {
                throw refused("compression ratio too high")
            }
        }
        target.openSink().use { sink ->
            if (entry.method == METHOD_STORED) {
                while (compressedRead < entry.compressedSize) {
                    val want = minOf(input.size.toLong(), entry.compressedSize - compressedRead).toInt()
                    if (archive.read(input, want) != want) throw refused("archive is truncated")
                    compressedRead += want
                    accept(want)
                    crc.update(input, 0, want)
                    sink.write(input, 0, want)
                }
            } else {
                RawInflater().use { inflater ->
                    var inputPosition = 0
                    var inputEnd = 0
                    while (true) {
                        if (inputPosition == inputEnd && compressedRead < entry.compressedSize) {
                            val want = minOf(input.size.toLong(), entry.compressedSize - compressedRead).toInt()
                            if (archive.read(input, want) != want) throw refused("archive is truncated")
                            inputPosition = 0
                            inputEnd = want
                            compressedRead += want
                        }
                        val status = inflater.run(input, inputPosition, inputEnd - inputPosition, output)
                        inputPosition += inflater.consumed
                        if (inflater.produced > 0) {
                            accept(inflater.produced)
                            crc.update(output, 0, inflater.produced)
                            sink.write(output, 0, inflater.produced)
                        }
                        if (status == Z_STREAM_END) break
                        val stalled = inflater.consumed == 0 && inflater.produced == 0
                        if ((status != Z_OK && status != Z_BUF_ERROR) || (stalled && inputPosition == inputEnd && compressedRead >= entry.compressedSize)) {
                            throw refused("entry is damaged")
                        }
                    }
                }
            }
        }
        if (crc.value != entry.crc) throw refused("entry checksum does not match")
    }
}

private fun dosDateTime(epochMillis: Long): Pair<Int, Int> {
    val seconds = (epochMillis / 1000).coerceAtLeast(315_532_800L)
    val days = (seconds / 86_400)
    val secondOfDay = (seconds % 86_400).toInt()
    val shifted = days + 719_468
    val era = shifted / 146_097
    val dayOfEra = shifted - era * 146_097
    val yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val monthIndex = (5 * dayOfYear + 2) / 153
    val day = (dayOfYear - (153 * monthIndex + 2) / 5 + 1).toInt()
    val month = (if (monthIndex < 10) monthIndex + 3 else monthIndex - 9).toInt()
    val year = (yearOfEra + era * 400 + if (month <= 2) 1 else 0).toInt()
    val date = ((year - 1980).coerceIn(0, 127) shl 9) or (month shl 5) or day
    val time = ((secondOfDay / 3600) shl 11) or (((secondOfDay % 3600) / 60) shl 5) or ((secondOfDay % 60) / 2)
    return date to time
}

private class WrittenEntry(val name: ByteArray, val date: Int, val time: Int, val crc: Long, val compressedSize: Long, val size: Long, val offset: Long)

private class CountingSink(private val sink: Sink) {
    var written = 0L
        private set

    val raw: Sink get() = sink

    fun write(bytes: ByteArray) {
        sink.write(bytes, 0, bytes.size)
        written += bytes.size
    }

    fun add(count: Long) {
        written += count
    }
}

/** Packs the files under [sources] into [partial] as deflated entries named relative to each source's parent. */
internal fun writeZip(sources: List<File>, partial: File) {
    val entries = ArrayList<WrittenEntry>()
    partial.openSink().use { rawSink ->
        val out = CountingSink(rawSink)
        val chunk = ByteArray(BUFFER_BYTES)
        val scratch = ByteArray(BUFFER_BYTES)
        for (source in sources) {
            val parentPath = source.parentFile?.path.orEmpty()
            for (file in walkTree(source)) {
                if (file.isDirectory || file.isSymbolicLink || !file.isFile) continue
                val name = file.path.removePrefix(parentPath).trimStart('/')
                if (entries.size >= 0xFFFF) throw IOException("too many files for one zip")
                val (date, time) = dosDateTime(file.lastModified())
                val offset = out.written
                if (offset > 0xFFFFFFFFL - 1) throw IOException("archive is too large for a zip")
                val nameBytes = name.encodeToByteArray()
                val local = ByteArray(30)
                local.put32(0, LOCAL_HEADER.toLong())
                local.put16(4, 20)
                local.put16(6, FLAG_DATA_DESCRIPTOR_AND_UTF8)
                local.put16(8, METHOD_DEFLATED)
                local.put16(10, time)
                local.put16(12, date)
                local.put16(26, nameBytes.size)
                out.write(local)
                out.write(nameBytes)
                val crc = Crc()
                var size = 0L
                var compressed = 0L
                file.openSource().use { input ->
                    RawDeflater().use { deflater ->
                        while (true) {
                            val read = input.readAtMostTo(chunk)
                            if (read <= 0) break
                            crc.update(chunk, 0, read)
                            size += read
                            compressed += deflater.feed(chunk, read, false, scratch, out.raw)
                        }
                        compressed += deflater.feed(chunk, 0, true, scratch, out.raw)
                    }
                }
                out.add(compressed)
                if (size > 0xFFFFFFFFL - 1) throw IOException("file is too large for a zip")
                val descriptor = ByteArray(16)
                descriptor.put32(0, DATA_DESCRIPTOR.toLong())
                descriptor.put32(4, crc.value)
                descriptor.put32(8, compressed)
                descriptor.put32(12, size)
                out.write(descriptor)
                entries += WrittenEntry(nameBytes, date, time, crc.value, compressed, size, offset)
            }
        }
        val directoryStart = out.written
        for (entry in entries) {
            val central = ByteArray(46)
            central.put32(0, CENTRAL_HEADER.toLong())
            central.put16(4, 20)
            central.put16(6, 20)
            central.put16(8, FLAG_DATA_DESCRIPTOR_AND_UTF8)
            central.put16(10, METHOD_DEFLATED)
            central.put16(12, entry.time)
            central.put16(14, entry.date)
            central.put32(16, entry.crc)
            central.put32(20, entry.compressedSize)
            central.put32(24, entry.size)
            central.put16(28, entry.name.size)
            central.put32(42, entry.offset)
            out.write(central)
            out.write(entry.name)
        }
        val directorySize = out.written - directoryStart
        val end = ByteArray(22)
        end.put32(0, END_OF_DIRECTORY.toLong())
        end.put16(8, entries.size)
        end.put16(10, entries.size)
        end.put32(12, directorySize)
        end.put32(16, directoryStart)
        out.write(end)
    }
}
