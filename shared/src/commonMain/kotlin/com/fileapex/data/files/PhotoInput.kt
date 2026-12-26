package com.fileapex.data.files

import kotlinx.io.Sink
import kotlinx.io.Source

internal fun damagedPhoto() = PhotoNotCleanedException("the photo is damaged")

/** Reads a photo front to back; every read that must not come up short throws [PhotoNotCleanedException]. */
internal class PhotoInput(private val source: Source) {
    private val buffer = ByteArray(64 * 1024)
    private var at = 0
    private var end = 0

    private fun more(): Boolean {
        if (at < end) return true
        at = 0
        end = source.readAtMostTo(buffer, 0, buffer.size).coerceAtLeast(0)
        return end > 0
    }

    fun next(): Int = if (more()) buffer[at++].toInt() and 0xFF else -1

    /** How many bytes there were for [into]. */
    fun fill(into: ByteArray): Int {
        var done = 0
        while (done < into.size && more()) {
            val count = minOf(end - at, into.size - done)
            buffer.copyInto(into, done, at, at + count)
            at += count
            done += count
        }
        return done
    }

    fun exactly(count: Int): ByteArray = ByteArray(count).also { if (fill(it) != count) throw damagedPhoto() }

    fun pass(count: Long, output: Sink?) {
        var left = count
        while (left > 0) {
            if (!more()) throw damagedPhoto()
            val part = minOf((end - at).toLong(), left).toInt()
            output?.write(buffer, at, at + part)
            at += part
            left -= part
        }
    }

    /** Copies everything before [stop] and steps over it. False when the file ended first. */
    fun copyUntil(stop: Byte, output: Sink): Boolean {
        while (more()) {
            val from = at
            while (at < end && buffer[at] != stop) at++
            output.write(buffer, from, at)
            if (at < end) {
                at++
                return true
            }
        }
        return false
    }
}
