@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.network.loopback

import com.fileapex.concurrent.AtomicBoolean
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.io.IOException
import platform.posix.AF_INET
import platform.posix.EAGAIN
import platform.posix.EINTR
import platform.posix.EINPROGRESS
import platform.posix.EWOULDBLOCK
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.POLLIN
import platform.posix.POLLOUT
import platform.posix.SHUT_WR
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.SO_NOSIGPIPE
import platform.posix.SO_RCVTIMEO
import platform.posix.SO_REUSEADDR
import platform.posix.accept
import platform.posix.bind
import platform.posix.connect
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.getsockname
import platform.posix.getsockopt
import platform.posix.listen
import platform.posix.pollfd
import platform.posix.poll
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.shutdown
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import platform.posix.strerror
import platform.posix.timeval
import kotlinx.cinterop.toKString
import kotlinx.cinterop.IntVar

private const val ACCEPT_SLICE_MS = 100
private const val LOOPBACK_ADDRESS = 0x7F000001u

/** Apple platforms are little endian, so network order is a byte swap; the libc macros are not visible to Kotlin. */
internal fun swap16(value: Int): UShort = (((value and 0xFF) shl 8) or ((value shr 8) and 0xFF)).toUShort()

internal fun swap32(value: UInt): UInt =
    ((value and 0xFFu) shl 24) or ((value and 0xFF00u) shl 8) or ((value shr 8) and 0xFF00u) or (value shr 24)

internal fun failure(what: String): IOException = IOException("$what: ${strerror(errno)?.toKString()}")

internal fun configure(fd: Int) {
    memScoped {
        val on = alloc<IntVar>().also { it.value = 1 }
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, on.ptr, sizeOf<IntVar>().convert())
    }
}

internal fun ipv4Address(ipv4: UInt, port: Int, block: (sockaddr_in) -> Unit) = memScoped {
    val address = alloc<sockaddr_in>()
    address.sin_len = sizeOf<sockaddr_in>().convert()
    address.sin_family = AF_INET.convert()
    address.sin_port = swap16(port)
    address.sin_addr.s_addr = swap32(ipv4)
    block(address)
}

private class PosixLoopbackConnection(private val fd: Int) : LoopbackConnection {
    private val closed = AtomicBoolean(false)

    override val localPort: Int = memScoped {
        val address = alloc<sockaddr_in>()
        val length = alloc<socklen_tVar>().also { it.value = sizeOf<sockaddr_in>().convert() }
        if (getsockname(fd, address.ptr.reinterpret<sockaddr>(), length.ptr) != 0) 0 else swap16(address.sin_port.toInt()).toInt()
    }

    override fun read(buffer: ByteArray): Int {
        if (buffer.isEmpty()) return 0
        while (true) {
            val count = buffer.usePinned { recv(fd, it.addressOf(0), buffer.size.convert(), 0) }.toInt()
            if (count >= 0) return if (count == 0) -1 else count
            when (errno) {
                EINTR -> continue
                EAGAIN, EWOULDBLOCK -> throw IOException("Read timed out")
                else -> throw failure("Read failed")
            }
        }
    }

    override fun write(bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            val sent = bytes.usePinned { send(fd, it.addressOf(offset), (bytes.size - offset).convert(), 0) }.toInt()
            if (sent < 0) {
                if (errno == EINTR) continue
                throw failure("Write failed")
            }
            offset += sent
        }
    }

    override fun shutdownOutput() {
        if (shutdown(fd, SHUT_WR) != 0 && errno != platform.posix.ENOTCONN) throw failure("Shutdown failed")
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) platform.posix.close(fd)
    }
}

private class PosixLoopbackServer(private val fd: Int, override val port: Int) : LoopbackServer {
    private val closedFlag = AtomicBoolean(false)

    override val isClosed: Boolean get() = closedFlag.get()

    override fun accept(): LoopbackConnection {
        while (true) {
            if (isClosed) throw IOException("Loopback server is closed")
            val ready = memScoped {
                val descriptor = alloc<pollfd>()
                descriptor.fd = fd
                descriptor.events = POLLIN.convert()
                poll(descriptor.ptr, 1u, ACCEPT_SLICE_MS)
            }
            if (ready < 0 && errno != EINTR) throw failure("Accept failed")
            if (ready <= 0) continue
            if (isClosed) throw IOException("Loopback server is closed")
            val accepted = accept(fd, null, null)
            if (accepted < 0) {
                if (errno == EINTR || errno == EAGAIN || errno == platform.posix.ECONNABORTED) continue
                throw failure("Accept failed")
            }
            configure(accepted)
            return PosixLoopbackConnection(accepted)
        }
    }

    /** The listening descriptor closes once the accept loop has seen the flag, so no thread polls a reused descriptor. */
    override fun close() {
        if (closedFlag.compareAndSet(false, true)) {
            platform.posix.usleep((ACCEPT_SLICE_MS * 2 * 1000).convert())
            platform.posix.close(fd)
        }
    }
}

actual fun openLoopbackServer(backlog: Int): LoopbackServer {
    val fd = socket(AF_INET, SOCK_STREAM, 0)
    if (fd < 0) throw failure("Socket failed")
    try {
        configure(fd)
        memScoped {
            val on = alloc<IntVar>().also { it.value = 1 }
            setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, on.ptr, sizeOf<IntVar>().convert())
        }
        ipv4Address(LOOPBACK_ADDRESS, 0) { address ->
            if (bind(fd, address.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) != 0) throw failure("Bind failed")
        }
        if (listen(fd, backlog) != 0) throw failure("Listen failed")
        val port = memScoped {
            val address = alloc<sockaddr_in>()
            val length = alloc<socklen_tVar>().also { it.value = sizeOf<sockaddr_in>().convert() }
            if (getsockname(fd, address.ptr.reinterpret<sockaddr>(), length.ptr) != 0) throw failure("getsockname failed")
            swap16(address.sin_port.toInt()).toInt()
        }
        return PosixLoopbackServer(fd, port)
    } catch (failure: IOException) {
        platform.posix.close(fd)
        throw failure
    }
}

actual fun connectLoopback(port: Int, connectTimeoutMs: Int, readTimeoutMs: Int): LoopbackConnection =
    connectIpv4(LOOPBACK_ADDRESS, port, connectTimeoutMs, readTimeoutMs)

/** The four bytes of a dotted IPv4 literal as one number, or null for anything else (names and IPv6 are not dialled here). */
internal fun parseIpv4(text: String): UInt? {
    val parts = text.split('.')
    if (parts.size != 4) return null
    var value = 0u
    for (part in parts) {
        val octet = part.toIntOrNull()?.takeIf { it in 0..255 && part.length <= 3 } ?: return null
        value = (value shl 8) or octet.toUInt()
    }
    return value
}

/** A plain TCP connection to an IPv4 peer. Same blocking contract as the loopback connection. */
internal fun connectTcp(host: String, port: Int, connectTimeoutMs: Int, readTimeoutMs: Int): LoopbackConnection {
    val address = parseIpv4(host) ?: throw IOException("Not an IPv4 address")
    return connectIpv4(address, port, connectTimeoutMs, readTimeoutMs)
}

private fun connectIpv4(target: UInt, port: Int, connectTimeoutMs: Int, readTimeoutMs: Int): LoopbackConnection {
    val fd = socket(AF_INET, SOCK_STREAM, 0)
    if (fd < 0) throw failure("Socket failed")
    try {
        configure(fd)
        val flags = fcntl(fd, F_GETFL)
        fcntl(fd, F_SETFL, flags or O_NONBLOCK)
        ipv4Address(target, port) { address ->
            val result = connect(fd, address.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert())
            if (result != 0) {
                if (errno != EINPROGRESS) throw failure("Connect failed")
                awaitConnected(fd, connectTimeoutMs)
            }
        }
        fcntl(fd, F_SETFL, flags)
        if (readTimeoutMs > 0) memScoped {
            val timeout = alloc<timeval>()
            timeout.tv_sec = (readTimeoutMs / 1000).convert()
            timeout.tv_usec = ((readTimeoutMs % 1000) * 1000).convert()
            setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, timeout.ptr, sizeOf<timeval>().convert())
        }
        return PosixLoopbackConnection(fd)
    } catch (failure: IOException) {
        platform.posix.close(fd)
        throw failure
    }
}

private fun awaitConnected(fd: Int, timeoutMs: Int) = memScoped {
    val descriptor = alloc<pollfd>()
    descriptor.fd = fd
    descriptor.events = POLLOUT.convert()
    val ready = poll(descriptor.ptr, 1u, timeoutMs.coerceAtLeast(1))
    if (ready == 0) throw IOException("Connect timed out")
    if (ready < 0) throw failure("Connect failed")
    val error = alloc<IntVar>()
    val length = alloc<socklen_tVar>().also { it.value = sizeOf<IntVar>().convert() }
    getsockopt(fd, SOL_SOCKET, SO_ERROR, error.ptr, length.ptr)
    if (error.value != 0) throw IOException("Connect failed: ${strerror(error.value)?.toKString()}")
}
