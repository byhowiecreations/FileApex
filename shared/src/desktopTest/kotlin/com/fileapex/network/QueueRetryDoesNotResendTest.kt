package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.domain.transfer.MultiCopyBroadcastEngine
import com.fileapex.domain.transfer.MultiCopyDestination
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.util.TestPorts
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A queue retry of a file the receiver already finished must not send it again or leave a "(1)" copy. */
class QueueRetryDoesNotResendTest {
    private lateinit var peerRoot: File
    private lateinit var local: File
    private lateinit var server: FileApexServer
    private lateinit var bridge: IrohStyleBridge
    private val client = FileApexClient(localDeviceId = { "self-test" })
    private val engine = MultiCopyBroadcastEngine(client)

    @Before
    fun setUp() {
        peerRoot = File(System.getProperty("java.io.tmpdir"), "fileapex-requeue-peer-" + System.nanoTime()).also { it.mkdirs() }
        local = File(System.getProperty("java.io.tmpdir"), "fileapex-requeue-local-" + System.nanoTime()).also { it.mkdirs() }
        val port = TestPorts.next()
        val bridgePort = TestPorts.next()
        server = FileApexServer(
            isDeviceRevoked = { _, _ -> false },
            port = port,
            bridgePort = bridgePort,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Peer", rootPath = peerRoot.absolutePath, sharePort = port) },
            isRosterMember = { true }
        ).also { it.start() }
        Thread.sleep(500)
        bridge = IrohStyleBridge(bridgePort, "self-test")
        IrohBridgePorts.add(bridge.port)
    }

    @After
    fun tearDown() {
        bridge.close()
        server.stop()
        IrohBridgePorts.clear()
        peerRoot.deleteRecursively()
        local.deleteRecursively()
    }

    private fun sourceOf(name: String, size: Int): MultiCopySource.Local {
        val file = File(local, name).also { it.writeBytes(ByteArray(size) { i -> (i * 31 + i / 7).toByte() }) }
        return MultiCopySource.Local(fileName = name, sizeBytes = file.length(), absolutePath = file.absolutePath)
    }

    private fun destination() = MultiCopyDestination.RemoteDevice(
        deviceId = "device-a",
        deviceName = "Peer",
        host = "127.0.0.1",
        port = bridge.port,
        absolutePath = File(peerRoot, "a.bin").absolutePath
    )

    private fun received() = peerRoot.listFiles().orEmpty().filter { it.isFile }.map { it.name }.sorted()

    @Test
    fun retryOfTheSameQueueRowKeepsASingleCopy() = runBlocking {
        val source = sourceOf("a.bin", 300_000)
        val first = engine.broadcast(listOf(source), listOf(destination()), transferKey = "row-1")
        assertTrue(first.single().failures.isEmpty())
        val second = engine.broadcast(listOf(source), listOf(destination()), transferKey = "row-1")
        assertTrue(second.single().failures.isEmpty())
        assertEquals(listOf("a.bin"), received())
    }

    @Test
    fun retryOfALargeFileKeepsASingleCopy() = runBlocking {
        val source = sourceOf("a.bin", 12 * 1024 * 1024)
        engine.broadcast(listOf(source), listOf(destination()), transferKey = "row-1")
        val second = engine.broadcast(listOf(source), listOf(destination()), transferKey = "row-1")
        assertTrue(second.single().failures.isEmpty())
        assertEquals(listOf("a.bin"), received())
    }

    @Test
    fun aNewSendOfTheSameFileStillArrivesAsASecondCopy() = runBlocking {
        val source = sourceOf("a.bin", 300_000)
        engine.broadcast(listOf(source), listOf(destination()), transferKey = "row-1")
        engine.broadcast(listOf(source), listOf(destination()), transferKey = "row-2")
        assertEquals(listOf("a (1).bin", "a.bin"), received())
    }

    @Test
    fun aSendWithoutAQueueRowStillArrivesAsASecondCopy() = runBlocking {
        val source = sourceOf("a.bin", 300_000)
        engine.broadcast(listOf(source), listOf(destination()))
        engine.broadcast(listOf(source), listOf(destination()))
        assertEquals(listOf("a (1).bin", "a.bin"), received())
    }
}
