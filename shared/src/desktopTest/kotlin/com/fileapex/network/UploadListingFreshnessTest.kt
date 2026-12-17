package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.util.TestPorts
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A folder listed before a file is sent to it lists that file the next time, small upload or large ranged one. */
class UploadListingFreshnessTest {
    private lateinit var server: FileApexServer
    private lateinit var bridge: IrohStyleBridge
    private lateinit var root: File
    private lateinit var local: File
    private val client = FileApexClient(localDeviceId = { "self-test" })

    @Before
    fun start() {
        root = File(System.getProperty("java.io.tmpdir"), "fileapex-fresh-peer-" + System.nanoTime()).also { it.mkdirs() }
        local = File(System.getProperty("java.io.tmpdir"), "fileapex-fresh-local-" + System.nanoTime()).also { it.mkdirs() }
        val port = TestPorts.next()
        val bridgePort = TestPorts.next()
        server = FileApexServer(
            isDeviceRevoked = { _, _ -> false },
            port = port,
            bridgePort = bridgePort,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Peer", rootPath = root.absolutePath, sharePort = port) },
            isRosterMember = { true }
        ).also { it.start() }
        Thread.sleep(500)
        bridge = IrohStyleBridge(bridgePort, "self-test")
        IrohBridgePorts.add(bridge.port)
    }

    @After
    fun stop() {
        bridge.close()
        server.stop()
        IrohBridgePorts.clear()
        root.deleteRecursively()
        local.deleteRecursively()
    }

    private fun names() = runBlocking { client.listFiles("127.0.0.1", bridge.port, root.absolutePath).map { it.name }.sorted() }

    private fun send(name: String, size: Int) = runBlocking {
        val source = File(local, name).also { file -> file.writeBytes(ByteArray(size) { (it * 31 + it / 7).toByte() }) }
        client.uploads.uploadFromLocal("127.0.0.1", bridge.port, source.absolutePath, File(root, name).absolutePath)
    }

    @Test
    fun aSmallUploadShowsInTheNextListing() {
        assertEquals(emptyList<String>(), names())
        send("small.bin", 10_000)
        assertEquals(listOf("small.bin"), names())
    }

    @Test
    fun aLargeRangedUploadShowsInTheNextListing() {
        assertEquals(emptyList<String>(), names())
        send("large.bin", (TransferRuntime.LARGE_FILE_THRESHOLD_BYTES + 3_000_001L).toInt())
        assertEquals(listOf("large.bin"), names())
    }
}
