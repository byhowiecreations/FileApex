package com.fileapex.network

import kotlinx.io.IOException

internal class HttpHead(val status: Int, val headers: Map<String, String>)

/** Reads one HTTP/1.1 response from a [PeerStream] with the same caps the JVM client applies. */
internal class HttpResponseReader(private val stream: PeerStream) {
    private val buffer = ByteArray(16 * 1024)
    private var position = 0
    private var limit = 0

    private fun fill(): Boolean {
        val read = stream.read(buffer)
        if (read < 0) return false
        position = 0
        limit = read
        return true
    }

    private fun readByte(): Int {
        if (position == limit && !fill()) return -1
        return buffer[position++].toInt() and 0xFF
    }

    private fun readLine(): String? {
        val line = StringBuilder()
        while (true) {
            val next = readByte()
            if (next < 0) return if (line.isEmpty()) null else line.toString()
            if (next == '\n'.code) break
            if (line.length >= MAX_HEADER_LINE_CHARS) throw IOException("HTTP header line too long")
            line.append(next.toChar())
        }
        if (line.endsWith('\r')) line.setLength(line.length - 1)
        return line.toString()
    }

    fun readHead(): HttpHead {
        var statusLine = readLine() ?: throw IOException("Peer closed before answering")
        while (statusLine.isEmpty()) statusLine = readLine() ?: throw IOException("Peer closed before answering")
        val parts = statusLine.split(' ', limit = 3)
        val status = parts.getOrNull(1)?.toIntOrNull()?.takeIf { parts[0].startsWith("HTTP/1.") && it in 100..599 }
            ?: throw IOException("Malformed HTTP status line")
        val headers = HashMap<String, String>()
        var count = 0
        while (true) {
            val line = readLine() ?: throw IOException("Peer closed inside the headers")
            if (line.isEmpty()) break
            if (++count > MAX_HEADER_LINES) throw IOException("Too many HTTP header lines")
            val colon = line.indexOf(':')
            if (colon <= 0) throw IOException("Malformed HTTP header")
            headers[line.substring(0, colon).lowercase()] = line.substring(colon + 1).trim()
        }
        return HttpHead(status, headers)
    }

    private suspend fun readExactly(count: Long, sink: suspend (ByteArray, Int, Int) -> Unit) {
        var remaining = count
        while (remaining > 0) {
            if (position == limit && !fill()) throw IOException("Body ended before its promised length")
            val take = minOf(remaining, (limit - position).toLong()).toInt()
            sink(buffer, position, take)
            position += take
            remaining -= take
        }
    }

    /** Passes the body to [sink] in the order it arrives; [maxBytes] caps what a body may cost. */
    suspend fun readBody(head: HttpHead, maxBytes: Long, sink: suspend (ByteArray, Int, Int) -> Unit) {
        if (head.status in 100..199 || head.status == 204 || head.status == 304) return
        var total = 0L
        val counted: (Int) -> Unit = { length ->
            total += length
            if (total > maxBytes) throw IOException("Peer response exceeds $maxBytes bytes")
        }
        val encoding = head.headers["transfer-encoding"]?.lowercase()
        val declared = head.headers["content-length"]?.toLongOrNull()
        when {
            encoding != null && encoding.contains("chunked") -> readChunks { data, offset, length -> counted(length); sink(data, offset, length) }
            declared != null -> {
                if (declared < 0 || declared > maxBytes) throw IOException("Peer response exceeds $maxBytes bytes")
                readExactly(declared) { data, offset, length -> counted(length); sink(data, offset, length) }
            }
            else -> readUntilClose { data, offset, length -> counted(length); sink(data, offset, length) }
        }
    }

    suspend fun readChunks(sink: suspend (ByteArray, Int, Int) -> Unit) {
        while (true) {
            val sizeLine = readLine() ?: throw IOException("Peer closed inside a chunked body")
            val size = sizeLine.substringBefore(';').trim().toLongOrNull(16)?.takeIf { it >= 0 } ?: throw IOException("Malformed chunk size")
            if (size == 0L) {
                while (true) {
                    val trailer = readLine() ?: break
                    if (trailer.isEmpty()) break
                }
                return
            }
            readExactly(size, sink)
            if (readLine() != "") throw IOException("Malformed chunk end")
        }
    }

    suspend fun readUntilClose(sink: suspend (ByteArray, Int, Int) -> Unit) {
        while (true) {
            if (position == limit && !fill()) return
            sink(buffer, position, limit - position)
            position = limit
        }
    }
}

internal object HttpRequestWriter {
    fun head(
        method: String,
        host: String,
        port: Int,
        pathWithQuery: String,
        accept: String?,
        contentType: String?,
        contentLength: Long?,
        chunked: Boolean
    ): ByteArray {
        val text = StringBuilder()
        text.append(method).append(' ').append(PeerPinHeader.stripPin(pathWithQuery)).append(" HTTP/1.1\r\n")
        text.append("Host: ").append(host).append(':').append(port).append("\r\n")
        text.append("Connection: close\r\n")
        PeerPinHeader.pinOf(pathWithQuery)?.let { text.append(PeerPinHeader.NAME).append(": ").append(it).append("\r\n") }
        accept?.let { text.append("Accept: ").append(it).append("\r\n") }
        contentType?.let { text.append("Content-Type: ").append(it).append("\r\n") }
        when {
            chunked -> text.append("Transfer-Encoding: chunked\r\n")
            contentLength != null -> text.append("Content-Length: ").append(contentLength).append("\r\n")
        }
        text.append("\r\n")
        return text.toString().encodeToByteArray()
    }

    fun chunk(data: ByteArray, offset: Int, length: Int): ByteArray {
        val prefix = (length.toString(16) + "\r\n").encodeToByteArray()
        val framed = ByteArray(prefix.size + length + 2)
        prefix.copyInto(framed)
        data.copyInto(framed, prefix.size, offset, offset + length)
        framed[framed.size - 2] = '\r'.code.toByte()
        framed[framed.size - 1] = '\n'.code.toByte()
        return framed
    }

    val lastChunk: ByteArray = "0\r\n\r\n".encodeToByteArray()
}
