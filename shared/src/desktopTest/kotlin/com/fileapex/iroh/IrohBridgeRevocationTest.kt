package com.fileapex.iroh

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A device the user removed must lose its Iroh access at once: no new streams, and no stream that was already open. */
class IrohBridgeRevocationTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val servers = mutableListOf<ServerSocket>()
    private val bridges = mutableListOf<IrohBridge>()

    @After
    fun tearDown() {
        runBlocking { bridges.forEach { it.stop() } }
        servers.forEach { runCatching { it.close() } }
        scope.cancel()
    }

    private fun bridge(link: IrohLink, serverPort: Int, allowed: MutableSet<String>): IrohBridge =
        IrohBridge(link, serverPort, { it in allowed }, scope).also { it.start(); bridges += it }

    /** Accepts one connection and reads until the other side closes, then counts down [closed]. */
    private fun startHoldingServer(accepted: CountDownLatch, closed: CountDownLatch, connections: AtomicInteger = AtomicInteger()): Int {
        val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        servers += server
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                connections.incrementAndGet()
                accepted.countDown()
                thread(isDaemon = true) {
                    socket.use {
                        runCatching { while (it.getInputStream().read() >= 0) { } }
                    }
                    closed.countDown()
                }
            }
        }
        return server.localPort
    }

    private fun countingServer(connections: AtomicInteger): Int = startHoldingServer(CountDownLatch(1), CountDownLatch(1), connections)

    private fun endsWithin(socket: Socket, seconds: Int): Boolean {
        socket.soTimeout = seconds * 1000
        return try {
            socket.getInputStream().read() < 0
        } catch (_: SocketTimeoutException) {
            false
        } catch (_: java.io.IOException) {
            true
        }
    }

    @Test
    fun aStreamAlreadyOpenFromARemovedPeerIsClosedAtOnce() = runBlocking {
        val (a, b) = memoryLinkPair()
        val accepted = CountDownLatch(1)
        val serverClosed = CountDownLatch(1)
        val serverPort = startHoldingServer(accepted, serverClosed)
        val sender = bridge(a, serverPort = 1, allowed = mutableSetOf("peer-b"))
        val allowedByReceiver = ConcurrentHashMap.newKeySet<String>().apply { add("peer-a") }
        val receiver = bridge(b, serverPort, allowedByReceiver)

        val port = sender.portFor("peer-b")
        val client = withContext(Dispatchers.IO) {
            Socket(InetAddress.getLoopbackAddress(), port).also { it.getOutputStream().write("GET /api/v1/files/list HTTP/1.1\r\n".encodeToByteArray()) }
        }
        assertTrue("the stream reached the server", accepted.await(5, TimeUnit.SECONDS))

        allowedByReceiver.remove("peer-a")
        receiver.revoke("peer-a")

        assertTrue("the server side of the stream was closed", serverClosed.await(5, TimeUnit.SECONDS))
        assertTrue("the removed peer's own socket was closed", withContext(Dispatchers.IO) { endsWithin(client, 5) })
        client.close()
    }

    @Test
    fun theLocalPortToARemovedPeerStopsAnswering() = runBlocking {
        val (a, b) = memoryLinkPair()
        val connections = AtomicInteger()
        val serverPort = countingServer(connections)
        val allowed = ConcurrentHashMap.newKeySet<String>().apply { add("peer-b") }
        val sender = bridge(a, serverPort = 1, allowed = allowed)
        bridge(b, serverPort, mutableSetOf("peer-a"))
        val port = sender.portFor("peer-b")

        allowed.remove("peer-b")
        sender.revoke("peer-b")

        val reached = withContext(Dispatchers.IO) {
            runCatching { Socket(InetAddress.getLoopbackAddress(), port).use { endsWithin(it, 2).not() } }.getOrDefault(false)
        }
        assertEquals("nothing reached the other device", 0, connections.get())
        assertTrue("the port gave no answer", !reached)
    }

    @Test
    fun anOutboundRequestToAPeerNoLongerAllowedIsRefusedEvenIfNobodyCalledRevoke() = runBlocking {
        val (a, b) = memoryLinkPair()
        val connections = AtomicInteger()
        val serverPort = countingServer(connections)
        val allowed = ConcurrentHashMap.newKeySet<String>().apply { add("peer-b") }
        val sender = bridge(a, serverPort = 1, allowed = allowed)
        bridge(b, serverPort, mutableSetOf("peer-a"))
        val port = sender.portFor("peer-b")

        allowed.remove("peer-b")
        withContext(Dispatchers.IO) {
            runCatching {
                Socket(InetAddress.getLoopbackAddress(), port).use {
                    it.getOutputStream().write("GET /api/v1/files/list HTTP/1.1\r\n\r\n".encodeToByteArray())
                    it.soTimeout = 3000
                    runCatching { it.getInputStream().readBytes() }
                }
            }
        }
        assertEquals("the request must not leave this device", 0, connections.get())
    }
}
