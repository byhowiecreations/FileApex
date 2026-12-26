package com.fileapex.data.files

import com.fileapex.io.RandomAccessFile
import com.fileapex.network.PeerDownloadClient
import com.fileapex.network.SocketFileStreamer
import com.fileapex.platform.ArchiveRefusedException

/** Reads parts of an archive that is on this device or on another one. */
interface ZipSource {
    val sizeBytes: Long

    /** Hands [length] bytes from [offset] to [onChunk], which has to use the array before it returns. */
    suspend fun stream(offset: Long, length: Long, onChunk: suspend (ByteArray, Int) -> Unit)
}

class LocalZipSource(private val path: String) : ZipSource {
    override val sizeBytes: Long = SocketFileStreamer.fileLength(path)

    override suspend fun stream(offset: Long, length: Long, onChunk: suspend (ByteArray, Int) -> Unit) {
        RandomAccessFile(path, "r").use { file ->
            file.seek(offset)
            val buffer = ByteArray(SocketFileStreamer.BUFFER_BYTES)
            var left = length
            while (left > 0) {
                val read = file.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (read <= 0) throw ArchiveRefusedException("archive is truncated")
                onChunk(buffer, read)
                left -= read
            }
        }
    }
}

/** Only the parts asked for cross the network, through the ranged download every paired device serves. */
class RemoteZipSource(
    private val host: String,
    private val port: Int,
    private val path: String,
    override val sizeBytes: Long,
    private val downloads: PeerDownloadClient
) : ZipSource {
    override suspend fun stream(offset: Long, length: Long, onChunk: suspend (ByteArray, Int) -> Unit) {
        if (length <= 0) return
        var left = length
        downloads.streamRemoteFile(host, port, path, offset, length) { chunk, count ->
            left -= count
            if (left < 0) throw ArchiveRefusedException("the device sent more than was asked for")
            onChunk(chunk, count)
        }
        if (left > 0) throw ArchiveRefusedException("archive is truncated")
    }
}
