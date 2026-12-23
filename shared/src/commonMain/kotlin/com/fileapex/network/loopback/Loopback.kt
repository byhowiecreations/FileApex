package com.fileapex.network.loopback

/** One TCP connection on the 127.0.0.1 leg between the HTTP server, the TLS front and the Iroh bridge. Blocking calls: use off the main thread. */
interface LoopbackConnection : AutoCloseable {
    val localPort: Int

    /** Bytes read into [buffer], or -1 when the other side has finished sending. */
    fun read(buffer: ByteArray): Int

    /** Writes every byte of [bytes] and flushes them. */
    fun write(bytes: ByteArray)

    /** Half-closes the sending side so the peer reads the end of the stream. */
    fun shutdownOutput()
}

interface LoopbackServer : AutoCloseable {
    val port: Int
    val isClosed: Boolean

    /** The next inbound connection; throws an IOException once the server is closed. */
    fun accept(): LoopbackConnection
}

/** A server on an ephemeral port of 127.0.0.1, always IPv4: the HTTP client dials the literal 127.0.0.1. */
expect fun openLoopbackServer(backlog: Int): LoopbackServer

/** Connects to 127.0.0.1:[port]. A [readTimeoutMs] above zero makes a silent read fail with an IOException. */
expect fun connectLoopback(port: Int, connectTimeoutMs: Int, readTimeoutMs: Int = 0): LoopbackConnection

/** One line without its terminator, or null when the connection ends before any byte. */
fun LoopbackConnection.readLine(): String? {
    val line = ArrayList<Byte>()
    val one = ByteArray(1)
    while (true) {
        if (read(one) < 0) return if (line.isEmpty()) null else line.toByteArray().decodeToString()
        if (one[0] == '\n'.code.toByte()) break
        line += one[0]
    }
    if (line.isNotEmpty() && line.last() == '\r'.code.toByte()) line.removeAt(line.size - 1)
    return line.toByteArray().decodeToString()
}
