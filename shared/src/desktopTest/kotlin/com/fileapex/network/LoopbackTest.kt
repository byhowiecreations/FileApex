package com.fileapex.network

import com.fileapex.network.loopback.connectLoopback
import com.fileapex.network.loopback.openLoopbackServer
import com.fileapex.network.loopback.readLine
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LoopbackTest {
    @Test fun bytesTravelBothWaysAndHalfCloseEndsTheStream() {
        openLoopbackServer(4).use { server ->
            assertTrue(server.port > 0)
            val client = connectLoopback(server.port, 2_000)
            val accepted = server.accept()
            client.write("ping".encodeToByteArray())
            val buffer = ByteArray(16)
            val n = accepted.read(buffer)
            assertEquals("ping", buffer.decodeToString(0, n))
            accepted.write(byteArrayOf(1, 2, 3))
            accepted.shutdownOutput()
            val back = ByteArray(8)
            assertEquals(3, client.read(back))
            assertArrayEquals(byteArrayOf(1, 2, 3), back.copyOf(3))
            assertEquals(-1, client.read(back))
            client.close()
            accepted.close()
        }
    }

    @Test fun readLineStripsTheTerminatorAndEndsWithNull() {
        openLoopbackServer(4).use { server ->
            val client = connectLoopback(server.port, 2_000)
            val accepted = server.accept()
            accepted.write("HTTP/1.1 204 No Content\r\nrest".encodeToByteArray())
            accepted.shutdownOutput()
            assertEquals("HTTP/1.1 204 No Content", client.readLine())
            assertEquals("rest", client.readLine())
            assertNull(client.readLine())
            client.close()
            accepted.close()
        }
    }

    @Test fun aClosedServerRefusesAndKnowsItIsClosed() {
        val server = openLoopbackServer(4)
        val port = server.port
        server.close()
        assertTrue(server.isClosed)
        try {
            connectLoopback(port, 1_000).close()
            fail("connecting to a closed server must fail")
        } catch (_: IOException) {
        }
    }

    @Test fun aSilentPeerTimesTheReadOut() {
        openLoopbackServer(4).use { server ->
            val client = connectLoopback(server.port, 2_000, readTimeoutMs = 150)
            val accepted = server.accept()
            try {
                client.read(ByteArray(4))
                fail("a silent peer must time the read out")
            } catch (_: IOException) {
            }
            client.close()
            accepted.close()
        }
    }
}
