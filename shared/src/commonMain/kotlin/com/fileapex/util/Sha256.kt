package com.fileapex.util

import com.fileapex.io.File
import com.fileapex.io.openSource
import com.fileapex.security.crypto.Sha256Digest
import com.fileapex.security.crypto.sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val READ_BYTES = 64 * 1024

fun sha256Hex(data: ByteArray): String = sha256(data).toHexString()

fun sha256HexFile(absolutePath: String): String {
    val digest = Sha256Digest()
    File(absolutePath).openSource().use { input ->
        val buffer = ByteArray(READ_BYTES)
        while (true) {
            val read = input.readAtMostTo(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toHexString()
}

/** Streams the file in bounded chunks off the main thread; cancelling the caller stops the read. [onProgress] gets the bytes read so far. */
suspend fun sha256HexFileStreaming(absolutePath: String, onProgress: (bytesRead: Long) -> Unit): String =
    withContext(Dispatchers.IO) {
        val digest = Sha256Digest()
        var total = 0L
        File(absolutePath).openSource().use { input ->
            val buffer = ByteArray(READ_BYTES)
            while (true) {
                ensureActive()
                val read = input.readAtMostTo(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                total += read
                onProgress(total)
            }
        }
        digest.digest().toHexString()
    }
