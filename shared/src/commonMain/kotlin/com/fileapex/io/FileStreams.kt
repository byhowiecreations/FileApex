package com.fileapex.io

import kotlinx.io.IOException
import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.writeString

/** A buffered reader of this file; the caller closes it. */
fun File.openSource(): Source = SystemFileSystem.source(Path(path)).buffered()

/** A buffered writer of this file, truncating it unless [append]; the caller closes it. */
fun File.openSink(append: Boolean = false): Sink = SystemFileSystem.sink(Path(path), append).buffered()

fun File.readBytes(): ByteArray = openSource().use { it.readByteArray() }

fun File.readText(): String = readBytes().decodeToString()

fun File.readLines(): List<String> = readText().lines().let { if (it.last().isEmpty()) it.dropLast(1) else it }

fun File.writeBytes(bytes: ByteArray) {
    openSink().use { it.write(bytes) }
}

fun File.writeText(text: String) {
    openSink().use { it.writeString(text) }
}

fun File.appendText(text: String) {
    openSink(append = true).use { it.writeString(text) }
}

/** Copies this file to [target]; an existing target is an error unless [overwrite]. */
fun File.copyTo(target: File, overwrite: Boolean = false): File {
    if (!overwrite && target.exists()) throw IOException("Target file already exists")
    openSource().use { input -> target.openSink().use { output -> input.transferTo(output) } }
    return target
}

/**
 * Reads until [length] bytes are in [buffer] at [offset] or the source ends. Returns the count, or -1 when the source
 * was already at its end. One call fills a whole transfer chunk, as a plain file stream read did.
 */
fun Source.readFully(buffer: ByteArray, offset: Int, length: Int): Int {
    var total = 0
    while (total < length) {
        val read = readAtMostTo(buffer, offset + total, offset + length)
        if (read < 0) return if (total == 0) -1 else total
        total += read
    }
    return total
}
