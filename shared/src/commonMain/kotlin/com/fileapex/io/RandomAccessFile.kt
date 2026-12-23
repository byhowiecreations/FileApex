package com.fileapex.io

import kotlinx.io.EOFException

/** Positioned reads and writes on one file. [mode] is "r" or "rw". */
expect class RandomAccessFile : AutoCloseable {
    constructor(file: File, mode: String)
    constructor(path: String, mode: String)

    fun read(buffer: ByteArray, offset: Int, length: Int): Int
    fun write(buffer: ByteArray, offset: Int, length: Int)
    fun seek(position: Long)
    fun length(): Long
    fun setLength(newLength: Long)
    override fun close()
}

/** Flushes written data to the storage device, as `FileChannel.force(false)`. */
expect fun RandomAccessFile.sync()

fun RandomAccessFile.read(buffer: ByteArray): Int = read(buffer, 0, buffer.size)

fun RandomAccessFile.write(buffer: ByteArray) = write(buffer, 0, buffer.size)

/** Reads exactly [length] bytes or throws [EOFException]. */
fun RandomAccessFile.readFully(buffer: ByteArray, offset: Int, length: Int) {
    var done = 0
    while (done < length) {
        val read = read(buffer, offset + done, length - done)
        if (read < 0) throw EOFException("file ended after $done of $length bytes")
        done += read
    }
}
