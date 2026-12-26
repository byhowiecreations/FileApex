package com.fileapex.data.files

import com.fileapex.io.File
import com.fileapex.io.length
import com.fileapex.io.openSink
import com.fileapex.io.openSource
import kotlinx.io.Sink

/**
 * Copies a HEIC or AVIF without its details. The file lists its content (picture tiles, camera details, edit history) by
 * position, so nothing may move: the details are overwritten where they lie. Content of a kind not known here is refused.
 */
internal object HeifCleaner {
    private const val LARGEST_META = 16L * 1024 * 1024
    private val pictures = setOf("hvc1", "hev1", "lhv1", "av01", "avc1", "vvc1", "j2k1", "grid", "iden", "iovl", "tmap", "mask")
    private val details = setOf("Exif", "mime", "uri ")
    private val metaParts = setOf("hdlr", "dinf", "pitm", "iinf", "iref", "iprp", "idat", "iloc", "grpl", "free", "skip")

    /** Properties that hold a written description or a time instead of something needed to show the picture. */
    private val telling = setOf("udes", "crtt", "mdft", "free", "skip")

    /** An empty list of camera details, which readers accept where nothing at all could count as damage. */
    private val noExif = byteArrayOf(0, 0, 0, 0, 0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8, 0, 0, 0, 0, 0, 0)
    private val freeType = "free".encodeToByteArray()

    private class Box(val type: String, val start: Long, val body: Long, val end: Long)

    /** [length] bytes from [start] become [head] followed by [fill]. */
    private class Blank(val start: Long, val length: Long, val head: ByteArray, val fill: Byte) {
        val end get() = start + length
        fun at(position: Long): Byte = (position - start).let { if (it < head.size) head[it.toInt()] else fill }
    }

    private class Extent(val start: Long, val length: Long)

    /** Returns true when something was taken out of [target]. */
    fun copy(source: File, target: File): Boolean {
        val boxes = topBoxes(source)
        val meta = boxes.singleOrNull { it.type == "meta" } ?: throw damagedPhoto()
        if (boxes.first().type != "ftyp" || boxes.any { it.type == "moov" || it.type == "moof" }) throw PhotoNotCleanedException("not a single photo")
        if (meta.end - meta.start > LARGEST_META) throw damagedPhoto()
        val bytes = source.openSource().use { input -> PhotoInput(input).run { pass(meta.start, null); exactly((meta.end - meta.start).toInt()) } }

        // Some phones add a short film behind the picture.
        val end = boxes.last { it.type == "ftyp" || it.type == "meta" || it.type == "mdat" }.end
        val blanks = Meta(bytes, meta, end).blanks() + boxes.filter { it.end <= end && it.type !in setOf("ftyp", "meta", "mdat") }.map(::blankBox)
        source.openSource().use { input -> target.openSink().use { copy(PhotoInput(input), it, end, blanks) } }
        return blanks.isNotEmpty() || end < source.length()
    }

    private fun copy(input: PhotoInput, output: Sink, end: Long, blanks: List<Blank>) {
        var at = 0L
        for (blank in blanks.sortedBy { it.start }) {
            // Two entries may point at the same details.
            if (blank.end <= at) continue
            if (blank.start > at) input.pass(blank.start - at, output)
            val from = maxOf(at, blank.start)
            input.pass(blank.end - from, null)
            for (position in from until blank.end) output.writeByte(blank.at(position))
            at = blank.end
        }
        input.pass(end - at, output)
    }

    private fun blankBox(box: Box) = Blank(box.start + 4, box.end - box.start - 4, if (box.body - box.start == 8L) freeType else throw damagedPhoto(), 0)

    private fun topBoxes(file: File): List<Box> = file.openSource().use { source ->
        val input = PhotoInput(source)
        val size = file.length()
        val boxes = mutableListOf<Box>()
        var at = 0L
        while (at < size) {
            val header = input.exactly(8)
            var length = Bytes(header).number(0, 4)
            var body = at + 8
            if (length == 1L) {
                length = Bytes(input.exactly(8)).number(0, 8)
                body += 8
            } else if (length == 0L) {
                length = size - at
            }
            if (length < body - at || length > size - at) throw damagedPhoto()
            boxes += Box(header.decodeToString(4, 8), at, body, at + length)
            at += length
            input.pass(at - body, null)
        }
        boxes
    }

    private class Bytes(val all: ByteArray) {
        fun number(at: Int, size: Int): Long {
            if (at < 0 || size > all.size - at) throw damagedPhoto()
            var value = 0L
            for (index in at until at + size) value = (value shl 8) or (all[index].toLong() and 0xFF)
            if (value < 0) throw damagedPhoto()
            return value
        }

        fun text(at: Int): String {
            if (at < 0 || at > all.size - 4) throw damagedPhoto()
            return all.decodeToString(at, at + 4)
        }
    }

    /** The list of contents, held in memory. Positions inside are relative to it, [Blank]s to the file, of which [fileEnd] bytes are kept. */
    private class Meta(all: ByteArray, private val box: Box, private val fileEnd: Long) {
        private val bytes = Bytes(all)
        private val parts = boxesIn((box.body - box.start).toInt() + 4, all.size)

        private fun boxesIn(from: Int, to: Int): List<Box> {
            val found = mutableListOf<Box>()
            var at = from
            while (at < to) {
                val length = bytes.number(at, 4)
                if (length < 8 || length > to - at) throw damagedPhoto()
                found += Box(bytes.text(at + 4), at.toLong(), at + 8L, at + length)
                at += length.toInt()
            }
            return found
        }

        private fun part(type: String) = parts.singleOrNull { it.type == type } ?: throw damagedPhoto()

        private fun inFile(part: Box) = Box(part.type, box.start + part.start, box.start + part.body, box.start + part.end)

        fun blanks(): List<Blank> {
            parts.firstOrNull { it.type !in metaParts }?.let { throw PhotoNotCleanedException("unknown part") }
            val types = itemTypes()
            types.values.firstOrNull { it !in pictures && it !in details }?.let { throw PhotoNotCleanedException("unknown content") }
            val places = itemPlaces()
            if (places.keys != types.keys) throw damagedPhoto()
            val (told, shown) = places.entries.partition { types.getValue(it.key) in details }
            val kept = shown.flatMap { it.value }
            val blanks = told.flatMap { (id, extents) ->
                extents.map { Blank(it.start, it.length, if (types[id] == "Exif" && it.length >= noExif.size && extents.size == 1) noExif else ByteArray(0), if (types[id] == "mime") ' '.code.toByte() else 0) }
            }
            if (blanks.any { blank -> kept.any { it.start < blank.end && blank.start < it.start + it.length } }) throw damagedPhoto()
            val properties = parts.filter { it.type == "iprp" }.flatMap { boxesIn(it.body.toInt(), it.end.toInt()) }.filter { it.type == "ipco" }
                .flatMap { boxesIn(it.body.toInt(), it.end.toInt()) }
            if (properties.any { it.type == "uuid" }) throw PhotoNotCleanedException("unknown property")
            return blanks + (properties.filter { it.type in telling } + parts.filter { it.type == "free" || it.type == "skip" }).map { blankBox(inFile(it)) }
        }

        private fun itemTypes(): Map<Long, String> {
            val list = part("iinf")
            val start = list.body.toInt()
            val countSize = if (bytes.number(start, 1) == 0L) 2 else 4
            val entries = boxesIn(start + 4 + countSize, list.end.toInt())
            if (entries.size.toLong() != bytes.number(start + 4, countSize)) throw damagedPhoto()
            return entries.associate { entry ->
                val at = entry.body.toInt()
                val version = bytes.number(at, 1)
                if (entry.type != "infe" || version !in 2L..3L) throw PhotoNotCleanedException("unknown list of contents")
                val idSize = if (version == 2L) 2 else 4
                bytes.number(at + 4, idSize) to bytes.text(at + 4 + idSize + 2)
            }.also { if (it.size != entries.size) throw damagedPhoto() }
        }

        private fun itemPlaces(): Map<Long, List<Extent>> {
            var at = part("iloc").body.toInt()
            fun take(size: Int): Long = bytes.number(at, size).also { at += size }
            val version = take(1)
            if (version > 2) throw PhotoNotCleanedException("unknown list of places")
            take(3)
            val sizes = take(2).toInt()
            val offsetSize = sizes shr 12
            val lengthSize = sizes shr 8 and 15
            val baseSize = sizes shr 4 and 15
            val indexSize = if (version == 0L) 0 else sizes and 15
            if (listOf(offsetSize, lengthSize, baseSize, indexSize).any { it != 0 && it != 4 && it != 8 }) throw damagedPhoto()
            val wide = if (version == 2L) 4 else 2
            val places = HashMap<Long, List<Extent>>()
            repeat(take(wide).toInt()) {
                val id = take(wide)
                val method = if (version == 0L) 0 else take(2) and 15
                // Data in another file, or inside another item.
                if (take(2) != 0L || method > 1) throw PhotoNotCleanedException("content kept elsewhere")
                val base = take(baseSize)
                val area = if (method == 1L) inFile(part("idat")) else Box("", 0, 0, fileEnd)
                val extents = List(take(2).toInt()) {
                    take(indexSize)
                    val offset = take(offsetSize)
                    val length = take(lengthSize)
                    val room = area.end - area.body
                    if (length == 0L || base > room || offset > room - base || length > room - base - offset) throw damagedPhoto()
                    Extent(area.body + base + offset, length)
                }
                if (places.put(id, extents) != null) throw damagedPhoto()
            }
            return places
        }
    }
}
