package com.fileapex.friends

import com.fileapex.friends.transfer.copyFriendSharedSource
import kotlinx.coroutines.*
import kotlinx.io.Buffer
import kotlinx.io.RawSource
import kotlinx.io.buffered
import kotlinx.io.readByteArray
import org.junit.Assert.*
import org.junit.Test

class FriendSharedCopyTest {
    private fun rawOf(bytes: ByteArray, onRead: (Long) -> Unit = {}): RawSource = object : RawSource {
        private var position = 0
        override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
            onRead(byteCount)
            if (position >= bytes.size) return -1
            val count = minOf(byteCount, (bytes.size - position).toLong()).toInt()
            sink.write(bytes, position, position + count)
            position += count
            return count.toLong()
        }
        override fun close() {}
    }

    @Test fun cancellationAfterAReadDoesNotWriteAnotherChunk() = runBlocking {
        val output = Buffer()
        val copying = launch(start = CoroutineStart.LAZY) {
            val context = currentCoroutineContext()
            val input = object : RawSource {
                override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
                    context.cancel()
                    sink.writeByte(42)
                    return 1
                }
                override fun close() {}
            }.buffered()
            copyFriendSharedSource(input, output)
        }
        copying.start()
        withTimeout(2_000) { copying.join() }
        assertTrue(copying.isCancelled)
        assertEquals(0L, output.size)
    }

    @Test fun stagingUsesBoundedBuffersAndPreservesEmptyFiles() = runBlocking {
        val bytes = ByteArray(100_003) { (it % 251).toByte() }
        var largestRead = 0L
        val output = Buffer()
        copyFriendSharedSource(rawOf(bytes) { largestRead = maxOf(largestRead, it) }.buffered(), output)
        assertArrayEquals(bytes, output.readByteArray())
        assertTrue(largestRead in 1..32_768)
        val empty = Buffer()
        copyFriendSharedSource(rawOf(byteArrayOf()).buffered(), empty)
        assertEquals(0L, empty.size)
    }
}
