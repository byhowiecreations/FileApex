package com.fileapex.data.files

import com.fileapex.io.File
import com.fileapex.io.length
import com.fileapex.io.name
import com.fileapex.io.openSink
import com.fileapex.io.openSource
import com.fileapex.platform.jpegOrientation
import kotlinx.io.IOException
import kotlinx.io.Sink

/** The photo is of a type, or damaged in a way, that leaves no certainty that its details are gone. */
class PhotoNotCleanedException(reason: String) : IOException(reason)

/**
 * Copies a JPEG, PNG, HEIC or AVIF without what cameras and editors write beside the picture. Only parts known to be needed
 * for showing it are copied, so an unknown block never slips through. The picture itself is not decoded and stays bit for bit the same.
 */
internal object PhotoStripper {
    enum class Kind { Jpeg, Png, Heif, OtherPhoto, NotAPhoto }

    private const val HEAD_BYTES = 16
    private val PNG_START = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val heifBrands = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "hevm", "hevs", "mif1", "mif2", "msf1", "avif", "avis")
    private val photoEndings = setOf(
        "jpg", "jpeg", "jpe", "png", "heic", "heif", "hif", "avif", "webp", "tif", "tiff", "jxl", "jp2",
        "dng", "cr2", "cr3", "crw", "nef", "nrw", "arw", "sr2", "srw", "raf", "orf", "rw2", "pef", "raw", "3fr", "iiq", "x3f"
    )
    private val pngChunksKept = setOf(
        "IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "sBIT", "bKGD", "hIST", "pHYs", "sPLT",
        "cICP", "mDCV", "cLLI", "acTL", "fcTL", "fdAT"
    )

    fun isPhotoName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in photoEndings

    /** Goes by the content; the name only decides for content that is not recognised. */
    fun kindOf(file: File): Kind {
        val head = ByteArray(HEAD_BYTES)
        val size = if (file.length() == 0L) 0 else file.openSource().use { PhotoInput(it).fill(head) }
        val text = head.decodeToString(0, size, throwOnInvalidSequence = false)
        fun at(index: Int, value: Int) = index < size && head[index] == value.toByte()
        return when {
            at(0, 0xFF) && at(1, 0xD8) && at(2, 0xFF) -> Kind.Jpeg
            size >= PNG_START.size && PNG_START.indices.all { head[it] == PNG_START[it] } -> Kind.Png
            size >= 12 && head.decodeToString(4, 8) == "ftyp" -> when (head.decodeToString(8, 12, throwOnInvalidSequence = false)) {
                in heifBrands -> Kind.Heif
                "crx " -> Kind.OtherPhoto
                else -> Kind.NotAPhoto
            }
            text.startsWith("RIFF") && size >= 12 && head.decodeToString(8, 12) == "WEBP" -> Kind.OtherPhoto
            text.startsWith("II*\u0000") || text.startsWith("MM\u0000*") || text.startsWith("FUJIFILM") -> Kind.OtherPhoto
            isPhotoName(file.name) -> Kind.OtherPhoto
            else -> Kind.NotAPhoto
        }
    }

    /** Returns true when something was left out of [target]. */
    fun copy(source: File, target: File, kind: Kind): Boolean = when (kind) {
        Kind.Jpeg -> source.openSource().use { input -> target.openSink().use { copyJpeg(PhotoInput(input), it) } }
        Kind.Png -> source.openSource().use { input -> target.openSink().use { copyPng(PhotoInput(input), it) } }
        Kind.Heif -> HeifCleaner.copy(source, target)
        else -> throw PhotoNotCleanedException("not a type that can be cleaned")
    }

    private fun copyJpeg(input: PhotoInput, output: Sink): Boolean {
        output.write(input.exactly(2))
        var removed = false
        var turned = false
        var pictureSeen = false
        var marker = nextMarker(input)
        while (true) {
            if (marker == JPEG_END) {
                output.writeMarker(marker)
                // Phones put a second picture or a short film behind the end, each with details of its own.
                return removed || input.next() >= 0
            }
            if (marker == 0x01 || marker in JPEG_RESTARTS) {
                output.writeMarker(marker)
                marker = nextMarker(input)
                continue
            }
            val size = input.exactly(2)
            val length = (size[0].toInt() and 0xFF shl 8) or (size[1].toInt() and 0xFF)
            if (length < 2) throw damagedPhoto()
            val body = input.exactly(length - 2)
            if (keepsJpegPart(marker, body)) {
                output.writeMarker(marker)
                output.write(size)
                output.write(body)
            } else {
                removed = true
                val orientation = if (marker == 0xE1 && !turned) jpegOrientation(JPEG_EXIF_START + size + body) else 1
                if (orientation != 1) {
                    output.write(orientationOnly(orientation))
                    turned = true
                }
            }
            if (marker == JPEG_SCAN) {
                pictureSeen = true
                // A download that broke off has no end; what is there is picture data.
                marker = copyScan(input, output) ?: return removed
            } else {
                marker = if (pictureSeen) nextMarkerOrNull(input) ?: return removed else nextMarker(input)
            }
        }
    }

    /** Copies compressed picture data up to the next marker, which is returned. Null when the file stops first. */
    private fun copyScan(input: PhotoInput, output: Sink): Int? {
        while (true) {
            if (!input.copyUntil(0xFF.toByte(), output)) return null
            var code = input.next()
            while (code == 0xFF) code = input.next()
            when {
                code < 0 -> return null
                code == 0 || code in JPEG_RESTARTS -> output.writeMarker(code)
                else -> return code
            }
        }
    }

    private fun nextMarker(input: PhotoInput): Int = nextMarkerOrNull(input) ?: throw damagedPhoto()

    private fun nextMarkerOrNull(input: PhotoInput): Int? {
        val first = input.next()
        if (first < 0) return null
        if (first != 0xFF) throw damagedPhoto()
        var code = input.next()
        while (code == 0xFF) code = input.next()
        return if (code <= 0) throw damagedPhoto() else code
    }

    /** Colour profile and the two headers a decoder needs stay; every other application block and comment goes. */
    private fun keepsJpegPart(marker: Int, body: ByteArray): Boolean = when (marker) {
        0xE0 -> body.startsWith("JFIF\u0000")
        0xE2 -> body.startsWith("ICC_PROFILE\u0000")
        0xEE -> body.startsWith("Adobe")
        in 0xE1..0xEF, 0xFE -> false
        else -> true
    }

    private fun orientationOnly(orientation: Int): ByteArray = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, 34) +
        "Exif\u0000\u0000MM\u0000*".encodeToByteArray() +
        byteArrayOf(0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0)

    private fun copyPng(input: PhotoInput, output: Sink): Boolean {
        output.write(input.exactly(PNG_START.size))
        var removed = false
        while (true) {
            val header = input.exactly(8)
            val length = header.take(4).fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xFF) }
            if (length > Int.MAX_VALUE) throw damagedPhoto()
            val type = header.decodeToString(4, 8)
            val keep = type in pngChunksKept
            if (keep) output.write(header) else removed = true
            input.pass(length + PNG_CHECKSUM_BYTES, output.takeIf { keep })
            if (type == "IEND") return removed || input.next() >= 0
        }
    }

    private const val JPEG_END = 0xD9
    private const val JPEG_SCAN = 0xDA
    private const val PNG_CHECKSUM_BYTES = 4L
    private val JPEG_RESTARTS = 0xD0..0xD7
    private val JPEG_EXIF_START = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte())

    private fun ByteArray.startsWith(text: String): Boolean = size >= text.length && text.indices.all { this[it] == text[it].code.toByte() }

    private fun Sink.writeMarker(marker: Int) {
        writeByte(0xFF.toByte())
        writeByte(marker.toByte())
    }
}
