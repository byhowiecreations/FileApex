package com.fileapex.network.loopback

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

private val loopbackV4: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

fun Socket.asLoopbackConnection(): LoopbackConnection = JvmLoopbackConnection(this)

private class JvmLoopbackConnection(private val socket: Socket) : LoopbackConnection {
    private val input = socket.getInputStream()
    private val output = socket.getOutputStream()

    init {
        socket.tcpNoDelay = true
    }

    override val localPort: Int get() = socket.localPort
    override fun read(buffer: ByteArray): Int = input.read(buffer)
    override fun write(bytes: ByteArray) {
        output.write(bytes)
        output.flush()
    }
    override fun shutdownOutput() = socket.shutdownOutput()
    override fun close() = socket.close()
}

private class JvmLoopbackServer(private val server: ServerSocket) : LoopbackServer {
    override val port: Int get() = server.localPort
    override val isClosed: Boolean get() = server.isClosed
    override fun accept(): LoopbackConnection = JvmLoopbackConnection(server.accept())
    override fun close() = server.close()
}

actual fun openLoopbackServer(backlog: Int): LoopbackServer = JvmLoopbackServer(ServerSocket(0, backlog, loopbackV4))

actual fun connectLoopback(port: Int, connectTimeoutMs: Int, readTimeoutMs: Int): LoopbackConnection {
    val socket = Socket()
    try {
        socket.connect(InetSocketAddress(loopbackV4, port), connectTimeoutMs)
        socket.soTimeout = readTimeoutMs
    } catch (e: java.io.IOException) {
        socket.close()
        throw e
    }
    return JvmLoopbackConnection(socket)
}
