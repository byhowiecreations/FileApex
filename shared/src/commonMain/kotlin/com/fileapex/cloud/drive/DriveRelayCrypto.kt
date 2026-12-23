package com.fileapex.cloud.drive

import com.fileapex.security.crypto.AesGcm
import com.fileapex.security.crypto.Sha256Digest
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.io.*
import kotlinx.io.Buffer
import kotlinx.io.EOFException
import kotlinx.io.IOException
import kotlinx.io.Source
import kotlinx.io.readByteArray

/**
 * Chunked AES-256-GCM for Drive relay files. Each chunk is sealed on its own with a counter nonce,
 * and the final chunk is flagged, so a tampered, reordered or truncated file fails to decrypt.
 * Memory use is one chunk regardless of file size.
 */
object DriveRelayCrypto {
    const val SCHEME = "FXE1"

    private const val CHUNK_BYTES = 1 shl 20
    private const val MAX_CHUNK_BYTES = 16 shl 20
    private const val TAG_BYTES = AesGcm.TAG_BYTES
    private const val PREFIX_BYTES = 7
    private const val HEADER_BYTES = 4 + 4 + PREFIX_BYTES
    private val MAGIC = SCHEME.encodeToByteArray()

    class Result(val plainSizeBytes: Long, val plainSha256: String)

    /** Test hook: sees every buffer that holds plain text, so a test can check it is zeroed afterwards. */
    internal var bufferSink: ((ByteArray) -> Unit)? = null

    private fun tracked(buffer: ByteArray): ByteArray = buffer.also { bufferSink?.invoke(it) }

    /** Size of the sealed file for [plainBytes] of content: the header plus one tag per chunk, and one chunk even when empty. */
    fun encryptedSize(plainBytes: Long): Long {
        val chunks = maxOf(1L, (plainBytes + CHUNK_BYTES - 1) / CHUNK_BYTES)
        return HEADER_BYTES + plainBytes + chunks * TAG_BYTES
    }

    fun newKey(): ByteArray = secureRandomBytes(AesGcm.KEY_BYTES)

    fun encryptFile(source: File, dest: File, key: ByteArray, checkCancelled: () -> Unit = {}): Result {
        val prefix = secureRandomBytes(PREFIX_BYTES)
        val header = Buffer().apply {
            write(MAGIC)
            writeInt(CHUNK_BYTES)
            write(prefix)
        }.readByteArray()
        val digest = Sha256Digest()
        var plainSize = 0L
        source.openSource().use { input ->
            dest.openSink().use { output ->
                output.write(header)
                var current = tracked(ByteArray(CHUNK_BYTES))
                var next = tracked(ByteArray(CHUNK_BYTES))
                try {
                    var currentLen = fill(input, current)
                    var counter = 0
                    while (true) {
                        checkCancelled()
                        val nextLen = if (currentLen == CHUNK_BYTES) fill(input, next) else 0
                        val last = nextLen == 0
                        digest.update(current, 0, currentLen)
                        plainSize += currentLen
                        output.write(AesGcm.seal(key, chunkNonce(prefix, counter, last), header, current, 0, currentLen))
                        if (last) break
                        counter += 1
                        val swap = current
                        current = next
                        next = swap
                        currentLen = nextLen
                    }
                } finally {
                    current.fill(0)
                    next.fill(0)
                }
            }
        }
        return Result(plainSize, digest.digest().toHexString())
    }

    fun decryptFile(source: File, dest: File, key: ByteArray, checkCancelled: () -> Unit = {}): Result {
        val digest = Sha256Digest()
        var plainSize = 0L
        source.openSource().use { input ->
            val header = ByteArray(HEADER_BYTES)
            if (fill(input, header) != HEADER_BYTES) throw EOFException("encrypted file header is incomplete")
            val buffer = Buffer().apply { write(header) }
            val magic = buffer.readByteArray(MAGIC.size)
            if (!magic.contentEquals(MAGIC)) throw IOException("not a FileApex encrypted file")
            val chunk = buffer.readInt()
            if (chunk !in 1..MAX_CHUNK_BYTES) throw IOException("unsupported chunk size")
            val prefix = buffer.readByteArray(PREFIX_BYTES)
            dest.openSink().use { output ->
                var current = tracked(ByteArray(chunk + TAG_BYTES))
                var next = tracked(ByteArray(chunk + TAG_BYTES))
                try {
                    var currentLen = fill(input, current)
                    if (currentLen < TAG_BYTES) throw EOFException("encrypted file is truncated")
                    var counter = 0
                    while (true) {
                        checkCancelled()
                        val nextLen = if (currentLen == chunk + TAG_BYTES) fill(input, next) else 0
                        val last = nextLen == 0
                        val plain = tracked(AesGcm.open(key, chunkNonce(prefix, counter, last), header, current, 0, currentLen))
                        try {
                            digest.update(plain)
                            plainSize += plain.size
                            output.write(plain)
                        } finally {
                            plain.fill(0)
                        }
                        if (last) break
                        if (nextLen < TAG_BYTES) throw EOFException("encrypted file is truncated")
                        counter += 1
                        val swap = current
                        current = next
                        next = swap
                        currentLen = nextLen
                    }
                } finally {
                    current.fill(0)
                    next.fill(0)
                }
            }
        }
        return Result(plainSize, digest.digest().toHexString())
    }

    private fun chunkNonce(prefix: ByteArray, counter: Int, last: Boolean): ByteArray =
        Buffer().apply {
            write(prefix)
            writeInt(counter)
            writeByte(if (last) 1 else 0)
        }.readByteArray()

    private fun fill(input: Source, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.readAtMostTo(buffer, total, buffer.size)
            if (read < 0) break
            total += read
        }
        return total
    }
}
