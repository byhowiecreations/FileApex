package com.fileapex.network.loopback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AppleLoopbackTest {
    @Test fun echoesBytesBothWaysAndSignalsEndOfStream() = runBlocking<Unit> {
        val server = openLoopbackServer(4)
        assertTrue(server.port in 1..65535)
        val serverSide = async(Dispatchers.IO) {
            server.accept().use { connection ->
                val buffer = ByteArray(64)
                val count = connection.read(buffer)
                connection.write(buffer.copyOf(count).reversedArray())
                assertEquals(-1, connection.read(buffer))
                connection.write("done".encodeToByteArray())
                connection.shutdownOutput()
            }
        }
        withContext(Dispatchers.IO) {
            connectLoopback(server.port, 2000).use { client ->
                client.write(byteArrayOf(1, 2, 3))
                val buffer = ByteArray(64)
                assertContentEquals(byteArrayOf(3, 2, 1), buffer.copyOf(client.read(buffer)))
                client.shutdownOutput()
                assertEquals("done", buffer.copyOf(client.read(buffer)).decodeToString())
                assertEquals(-1, client.read(buffer))
            }
        }
        serverSide.await()
        server.close()
    }

    @Test fun largeWritesArriveWholeInOrder() = runBlocking<Unit> {
        val server = openLoopbackServer(4)
        val payload = ByteArray(3_000_000) { (it * 31).toByte() }
        val reader = async(Dispatchers.IO) {
            server.accept().use { connection ->
                val received = ByteArray(payload.size)
                var offset = 0
                val chunk = ByteArray(65_536)
                while (true) {
                    val count = connection.read(chunk)
                    if (count < 0) break
                    chunk.copyInto(received, offset, 0, count)
                    offset += count
                }
                assertEquals(payload.size, offset)
                received
            }
        }
        withContext(Dispatchers.IO) {
            connectLoopback(server.port, 2000).use { it.write(payload); it.shutdownOutput() }
        }
        assertContentEquals(payload, reader.await())
        server.close()
    }

    @Test fun closingTheServerEndsAWaitingAcceptWithAnIoException() = runBlocking<Unit> {
        val server = openLoopbackServer(1)
        val waiting = async(Dispatchers.IO) { runCatching { server.accept() }.exceptionOrNull() }
        withContext(Dispatchers.IO) { platform.posix.usleep(150_000u) }
        server.close()
        assertTrue(server.isClosed)
        assertTrue(waiting.await() is IOException)
        assertFailsWith<IOException> { server.accept() }
    }

    @Test fun silentReadTimesOutAndRefusedConnectFails() = runBlocking<Unit> {
        val server = openLoopbackServer(1)
        val accepted = async(Dispatchers.IO) { server.accept() }
        withContext(Dispatchers.IO) {
            connectLoopback(server.port, 2000, readTimeoutMs = 200).use { client ->
                assertFailsWith<IOException> { client.read(ByteArray(8)) }
            }
        }
        accepted.await().close()
        val closedPort = server.port
        server.close()
        assertFailsWith<IOException> { connectLoopback(closedPort, 500) }
    }

    @Test fun readLineStripsTerminators() = runBlocking<Unit> {
        val server = openLoopbackServer(1)
        val serverSide = async(Dispatchers.IO) { server.accept().use { it.write("one\r\ntwo\n".encodeToByteArray()); it.shutdownOutput() } }
        withContext(Dispatchers.IO) {
            connectLoopback(server.port, 2000).use {
                assertEquals("one", it.readLine())
                assertEquals("two", it.readLine())
                assertEquals(null, it.readLine())
            }
        }
        serverSide.await()
        server.close()
    }

    @Test fun closingAConnectionEndsAReadBlockedOnAnotherThread() = runBlocking<Unit> {
        val server = openLoopbackServer(1)
        val accepted = async(Dispatchers.IO) { server.accept() }
        val client = withContext(Dispatchers.IO) { connectLoopback(server.port, 2000) }
        val peer = accepted.await()
        val blocked = async(Dispatchers.IO) { runCatching { client.read(ByteArray(8)) }.getOrDefault(-1) }
        withContext(Dispatchers.IO) { platform.posix.usleep(150_000u) }
        client.close()
        assertEquals(-1, kotlinx.coroutines.withTimeout(3000) { blocked.await() })
        peer.close()
        server.close()
    }
}
