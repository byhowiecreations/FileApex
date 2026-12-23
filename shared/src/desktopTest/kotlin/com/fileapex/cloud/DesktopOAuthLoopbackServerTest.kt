package com.fileapex.cloud

import com.fileapex.util.TestPorts
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A taken loopback port must fail start() synchronously for the caller, never later on a worker thread. */
class DesktopOAuthLoopbackServerTest {
    private val holders = mutableListOf<ServerSocket>()
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun watchThreads() {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> uncaught += error }
    }

    @After
    fun cleanUp() {
        DesktopOAuthLoopbackServer.stop()
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        holders.forEach { it.close() }
        holders.clear()
    }

    @Test
    fun takenPortFailsStartSynchronouslyWithoutUncaughtWorkerException() {
        val port = TestPorts.next()
        holders += ServerSocket(port, 1, InetAddress.getLoopbackAddress())

        val failure = runCatching {
            DesktopOAuthLoopbackServer.start(port = port) {}
        }.exceptionOrNull()

        assertTrue("expected IllegalStateException, got $failure", failure is IllegalStateException)
        assertTrue("expected IOException cause, got ${failure?.cause}", failure?.cause is IOException)
        Thread.sleep(300)
        assertTrue("bind failure must not reach a worker thread: $uncaught", uncaught.isEmpty())
    }

    @Test
    fun retrySucceedsOncePortIsFreed() {
        val port = TestPorts.next()
        val holder = ServerSocket(port, 1, InetAddress.getLoopbackAddress())
        holders += holder

        assertTrue(runCatching { DesktopOAuthLoopbackServer.start(port = port) {} }.isFailure)

        holder.close()
        holders.remove(holder)

        DesktopOAuthLoopbackServer.start(port = port) {}
        Socket(InetAddress.getLoopbackAddress(), port).use { }
        Thread.sleep(100)
        assertTrue("no uncaught errors expected: $uncaught", uncaught.isEmpty())
    }
}
