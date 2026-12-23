@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.network.loopback

import com.fileapex.concurrent.AtomicBoolean
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.io.IOException
import platform.darwin.inet_ntop
import platform.posix.AF_INET
import platform.posix.EINTR
import platform.posix.INET_ADDRSTRLEN
import platform.posix.POLLIN
import platform.posix.SOCK_DGRAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_REUSEADDR
import platform.posix.bind
import platform.posix.close
import platform.posix.errno
import platform.posix.getsockname
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recvfrom
import platform.posix.sendto
import platform.posix.setsockopt
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar

internal class Datagram(val bytes: ByteArray, val fromHost: String)

/** A bound IPv4 UDP socket. [receive] waits up to a timeout and returns null when nothing came. */
internal class UdpReceiver private constructor(private val fd: Int, val port: Int) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    fun receive(timeoutMs: Int): Datagram? {
        if (closed.get()) return null
        val ready = memScoped {
            val poller = alloc<pollfd>()
            poller.fd = fd
            poller.events = POLLIN.convert()
            var result: Int
            do {
                result = poll(poller.ptr, 1u, timeoutMs)
            } while (result < 0 && errno == EINTR)
            result
        }
        if (ready <= 0 || closed.get()) return null
        val buffer = ByteArray(MAX_DATAGRAM_BYTES)
        return memScoped {
            val from = alloc<sockaddr_in>()
            val length = alloc<socklen_tVar>().also { it.value = sizeOf<sockaddr_in>().convert() }
            val count = buffer.usePinned { recvfrom(fd, it.addressOf(0), buffer.size.convert(), 0, from.ptr.reinterpret<sockaddr>(), length.ptr) }.toInt()
            if (count < 0) return@memScoped null
            val text = ByteArray(INET_ADDRSTRLEN)
            val host = text.usePinned { inet_ntop(AF_INET, from.sin_addr.ptr, it.addressOf(0), INET_ADDRSTRLEN.convert())?.toKString() }.orEmpty()
            Datagram(buffer.copyOf(count), host)
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) close(fd)
    }

    companion object {
        private const val MAX_DATAGRAM_BYTES = 2048

        /** Binds [port] on every interface; 0 picks a free one. */
        fun open(port: Int): UdpReceiver {
            val fd = socket(AF_INET, SOCK_DGRAM, 0)
            if (fd < 0) throw failure("UDP socket failed")
            try {
                memScoped {
                    val on = alloc<IntVar>().also { it.value = 1 }
                    setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, on.ptr, sizeOf<IntVar>().convert())
                }
                ipv4Address(0u, port) { address ->
                    if (bind(fd, address.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) != 0) throw failure("UDP bind failed")
                }
                val bound = memScoped {
                    val address = alloc<sockaddr_in>()
                    val length = alloc<socklen_tVar>().also { it.value = sizeOf<sockaddr_in>().convert() }
                    if (getsockname(fd, address.ptr.reinterpret<sockaddr>(), length.ptr) != 0) throw failure("UDP getsockname failed")
                    swap16(address.sin_port.toInt()).toInt()
                }
                return UdpReceiver(fd, bound)
            } catch (e: IOException) {
                close(fd)
                throw e
            }
        }
    }
}

/** Sends each payload as one datagram to an IPv4 [host]. */
internal fun sendUdpDatagrams(host: String, port: Int, payloads: List<ByteArray>) {
    val target = parseIpv4(host) ?: throw IOException("Not an IPv4 address")
    val fd = socket(AF_INET, SOCK_DGRAM, 0)
    if (fd < 0) throw failure("UDP socket failed")
    try {
        ipv4Address(target, port) { address ->
            for (payload in payloads) {
                val sent = payload.usePinned { sendto(fd, it.addressOf(0), payload.size.convert(), 0, address.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) }
                if (sent < 0) throw failure("UDP send failed")
            }
        }
    } finally {
        close(fd)
    }
}
