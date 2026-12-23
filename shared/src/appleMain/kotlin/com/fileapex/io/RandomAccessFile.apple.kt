@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package com.fileapex.io

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.io.IOException
import platform.posix.O_CREAT
import platform.posix.O_RDONLY
import platform.posix.O_RDWR
import platform.posix.close
import platform.posix.errno
import platform.posix.fstat
import platform.posix.fsync
import platform.posix.ftruncate
import platform.posix.open
import platform.posix.pread
import platform.posix.pwrite
import platform.posix.stat
import platform.posix.strerror
import kotlinx.cinterop.toKString

actual class RandomAccessFile private constructor(private val descriptor: Int, private val label: String) : AutoCloseable {
    private var position = 0L
    private var closed = false

    actual constructor(file: File, mode: String) : this(openDescriptor(file.path, mode), file.name)
    actual constructor(path: String, mode: String) : this(openDescriptor(path, mode), File(path).name)

    actual fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        require(offset >= 0 && length >= 0 && offset + length <= buffer.size) { "range outside the buffer" }
        if (length == 0) return 0
        ensureOpen()
        val count = buffer.usePinned { pread(descriptor, it.addressOf(offset), length.convert(), position) }.toInt()
        if (count < 0) fail("read")
        if (count == 0) return -1
        position += count
        return count
    }

    actual fun write(buffer: ByteArray, offset: Int, length: Int) {
        require(offset >= 0 && length >= 0 && offset + length <= buffer.size) { "range outside the buffer" }
        ensureOpen()
        var done = 0
        while (done < length) {
            val count = buffer.usePinned { pwrite(descriptor, it.addressOf(offset + done), (length - done).convert(), position) }.toInt()
            if (count <= 0) fail("write")
            done += count
            position += count
        }
    }

    actual fun seek(position: Long) {
        require(position >= 0) { "negative position" }
        this.position = position
    }

    actual fun length(): Long {
        ensureOpen()
        return memScoped {
            val info = alloc<stat>()
            if (fstat(descriptor, info.ptr) != 0) fail("length")
            info.st_size
        }
    }

    actual fun setLength(newLength: Long) {
        ensureOpen()
        if (ftruncate(descriptor, newLength) != 0) fail("resize")
    }

    internal fun force() {
        ensureOpen()
        if (fsync(descriptor) != 0) fail("sync")
    }

    actual override fun close() {
        if (closed) return
        closed = true
        close(descriptor)
    }

    private fun ensureOpen() {
        if (closed) throw IOException("file is closed: $label")
    }

    private fun fail(what: String): Nothing = throw IOException("$what failed (${strerror(errno)?.toKString()}): $label")

    private companion object {
        fun openDescriptor(path: String, mode: String): Int {
            require(mode == "r" || mode == "rw") { "mode must be r or rw" }
            val flags = if (mode == "r") O_RDONLY else O_RDWR or O_CREAT
            val descriptor = open(path, flags, 0b110_100_100)
            if (descriptor < 0) {
                val reason = strerror(errno)?.toKString()
                if (errno == platform.posix.ENOENT) throw kotlinx.io.files.FileNotFoundException("$reason: ${File(path).name}")
                throw IOException("open failed ($reason): ${File(path).name}")
            }
            return descriptor
        }
    }
}

actual fun RandomAccessFile.sync() = force()
