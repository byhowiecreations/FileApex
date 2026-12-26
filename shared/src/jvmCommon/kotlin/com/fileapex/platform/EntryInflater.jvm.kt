package com.fileapex.platform

import java.util.zip.DataFormatException
import java.util.zip.Inflater

internal actual class EntryInflater : AutoCloseable {
    private val inflater = Inflater(true)
    actual val finished: Boolean get() = inflater.finished()
    private var used = 0
    actual val consumed: Int get() = used

    actual fun inflate(input: ByteArray, offset: Int, length: Int, output: ByteArray): Int {
        inflater.setInput(input, offset, length)
        val produced = try {
            inflater.inflate(output)
        } catch (damaged: DataFormatException) {
            throw ArchiveRefusedException("entry is damaged: ${damaged.message}")
        }
        used = length - inflater.remaining
        return produced
    }

    actual override fun close() = inflater.end()
}
