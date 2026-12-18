package com.fileapex.cli

import com.fileapex.cli.ipc.CliAppStatus
import com.fileapex.cli.ipc.CliIpcClient
import com.fileapex.cli.ipc.CliIpcDaemon
import com.fileapex.platform.LocalIpc
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CliIpcClientFailureTest {
    @get:Rule val temp = TemporaryFolder()

    /** A listener standing in for the app: it answers the hello with [answer], reads the request line when it accepted, then closes. */
    private fun fakeApp(answer: Int, body: () -> Unit) {
        LocalIpc.listen(LocalIpc.directoryFor(temp.root), CliIpcDaemon.SOCKET).use { listener ->
            val thread = Thread {
                runCatching {
                    listener.accept().use { s ->
                        s.soTimeout = 3000
                        while (s.input.read().let { it != -1 && it != '\n'.code }) { }
                        s.output.write(answer); s.output.flush()
                        if (answer == 1) while (s.input.read().let { it != -1 && it != '\n'.code }) { }
                    }
                }
            }.apply { isDaemon = true; start() }
            body()
            thread.join(5000)
        }
    }

    private fun <T> captureErr(block: () -> T): Pair<T, String> {
        val original = System.err
        val bytes = ByteArrayOutputStream()
        System.setErr(PrintStream(bytes, true))
        try { return block() to bytes.toString() } finally { System.setErr(original) }
    }

    @Test fun nothingListeningMeansTheAppIsNotRunning() {
        assertNull(CliIpcClient.forwardCommand(listOf("devices"), temp.root.path, temp.root))
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(temp.root))
    }

    @Test fun aConnectionLostBeforeTheResultIsAFailureNotSuccess() = fakeApp(1) {
        val (code, err) = captureErr { CliIpcClient.forwardCommand(listOf("devices"), temp.root.path, temp.root) }
        assertEquals(1, code)
        assertTrue(err, err.contains("lost"))
    }

    @Test fun aRefusedHelloIsReportedAndNotCalledNotRunning() {
        fakeApp(0) {
            val (code, err) = captureErr { CliIpcClient.forwardCommand(listOf("devices"), temp.root.path, temp.root) }
            assertEquals(1, code)
            assertTrue(err, err.contains("refused"))
        }
        fakeApp(0) { assertEquals(CliAppStatus.Refused, CliIpcClient.appStatus(temp.root)) }
    }

    @Test fun aRunningDaemonIsReportedAsRunning() {
        assertTrue(CliIpcDaemon.start(temp.root))
        try {
            assertEquals(CliAppStatus.Running, CliIpcClient.appStatus(temp.root))
        } finally { CliIpcDaemon.stop() }
    }
}
