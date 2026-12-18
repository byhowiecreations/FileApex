package com.fileapex.cli

import com.fileapex.cli.ipc.CliIpcClient
import com.fileapex.cli.ipc.CliIpcDaemon
import com.fileapex.platform.LocalConnection
import com.fileapex.platform.LocalIpc
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CliIpcAuthenticationTest {
    @get:Rule val temp = TemporaryFolder()

    @After fun stop() { CliIpcDaemon.stop() }

    private fun connect(): LocalConnection = LocalIpc.connect(LocalIpc.directoryFor(temp.root), CliIpcDaemon.SOCKET, 1000).also { it.soTimeout = 5_000 }

    private fun hello(connection: LocalConnection, text: String): Int {
        connection.output.write("$text\n".encodeToByteArray())
        connection.output.flush()
        return connection.input.read()
    }

    @Test fun aClientThatDoesNotSpeakTheCliProtocolIsRefusedAndTheCliIsServed() {
        assertTrue(CliIpcDaemon.start(temp.root))
        connect().use { assertEquals(0, hello(it, "fileapex-ipc 1 launch")) }
        connect().use { assertEquals(0, hello(it, "fileapex-ipc 2 cli")) }
        assertTrue(CliIpcClient.isDaemonRunning(temp.root))
        assertEquals(0, CliIpcClient.forwardCommand(listOf("help"), temp.root.path, temp.root))
    }

    @Test fun aClientThatSendsNoRequestIsDropped() {
        assertTrue(CliIpcDaemon.start(temp.root, 300))
        connect().use { connection ->
            assertEquals(1, hello(connection, "fileapex-ipc 1 cli"))
            assertEquals(-1, connection.input.read())
        }
    }

    @Test fun anOversizedRequestLineIsRefusedWithoutBeingBuffered() {
        assertTrue(CliIpcDaemon.start(temp.root, 5_000))
        connect().use { connection ->
            assertEquals(1, hello(connection, "fileapex-ipc 1 cli"))
            val chunk = ByteArray(8192) { 'a'.code.toByte() }
            val closed = runCatching { repeat(256) { connection.output.write(chunk); connection.output.flush() } }
            val end = runCatching { connection.input.read() }
            // Closing a socket that still has unread bytes ends in a reset, so a refusal reads as a failed write, a clean end, or a
            // reset. Only a read timeout (the line was buffered and the connection kept) or data coming back is a failure.
            assertTrue("write=$closed read=$end", closed.isFailure || end.getOrNull() == -1 || end.exceptionOrNull() is java.io.IOException && end.exceptionOrNull() !is java.net.SocketTimeoutException)
        }
    }
}
