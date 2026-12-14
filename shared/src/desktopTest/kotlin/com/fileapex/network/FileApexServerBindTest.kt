package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.util.TestPorts
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A port that is already taken must fail `start()` where the caller can see it, never later on a worker thread. */
class FileApexServerBindTest {
    private val holders = mutableListOf<ServerSocket>()
    private val servers = mutableListOf<FileApexServer>()
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun watchThreads() {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> uncaught += error }
    }

    @After
    fun cleanUp() {
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        servers.forEach { it.stop(gracePeriodMillis = 0, timeoutMillis = 250) }
        holders.forEach { it.close() }
    }

    private fun occupy(port: Int, address: InetAddress? = null) {
        holders += if (address == null) ServerSocket(port) else ServerSocket(port, 1, address)
    }

    private fun server(port: Int, bridgePort: Int = 0, logs: MutableList<String> = mutableListOf()) = FileApexServer(
        port = port,
        bridgePort = bridgePort,
        identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = System.getProperty("java.io.tmpdir"), sharePort = port) },
        onlineDeviceIds = { emptySet() },
        onLog = { message, _ -> logs += message }
    ).also { servers += it }

    @Test
    fun aTakenSharePortFailsStartAndLeavesTheServerStopped() {
        val port = TestPorts.next()
        occupy(port)
        val server = server(port)

        val failure = runCatching { server.start() }.exceptionOrNull()

        assertTrue("start must report the bind failure, got $failure", failure is IOException)
        assertFalse(server.isRunning)
        Thread.sleep(300)
        assertTrue("the failure must not reach a worker thread: $uncaught", uncaught.isEmpty())
    }

    @Test
    fun aTakenBridgePortFailsStartToo() {
        val port = TestPorts.next()
        val bridge = TestPorts.next()
        occupy(bridge, InetAddress.getLoopbackAddress())
        val server = server(port, bridgePort = bridge)

        val failure = runCatching { server.start() }.exceptionOrNull()

        assertTrue("got $failure", failure is IOException)
        assertFalse(server.isRunning)
        Thread.sleep(300)
        assertTrue(uncaught.toString(), uncaught.isEmpty())
    }

    @Test
    fun aFailedStartCanBeRetriedOnceThePortIsFree() {
        val port = TestPorts.next()
        occupy(port)
        val server = server(port)
        assertTrue(runCatching { server.start() }.isFailure)

        holders.removeAll { it.close(); true }
        server.start()

        assertTrue(server.isRunning)
        Socket(InetAddress.getLoopbackAddress(), port).use { }
    }

    @Test
    fun theBridgeConnectorTakesItsPortFromTheSystemAtBindTime() {
        val port = TestPorts.next()
        val server = server(port, bridgePort = FileApexServer.EPHEMERAL_BRIDGE_PORT)

        server.start()

        val bridge = server.boundBridgePort
        assertTrue("the real bridge port is known after start", bridge > 0)
        assertFalse(bridge == port)
        Socket(InetAddress.getLoopbackAddress(), bridge).use { }
    }

    @Test
    fun anEphemeralBridgeNeverFailsBecauseAnotherPortIsBusy() {
        val taken = TestPorts.next()
        occupy(taken)
        val ports = (1..5).map {
            val server = server(TestPorts.next(), bridgePort = FileApexServer.EPHEMERAL_BRIDGE_PORT)
            server.start()
            server.boundBridgePort
        }
        assertEquals(5, ports.toSet().size)
        assertTrue(taken !in ports)
    }

    @Test
    fun withoutABridgeNoBridgePortIsReported() {
        val server = server(TestPorts.next())
        server.start()
        assertEquals(0, server.boundBridgePort)
    }
}
