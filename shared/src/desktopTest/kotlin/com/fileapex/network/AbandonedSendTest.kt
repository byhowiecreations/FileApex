package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.transfer.MultiCopyBroadcastEngine
import com.fileapex.domain.transfer.MultiCopyDestination
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.PeerTransferStatus
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.domain.transfer.TransferTransactionIds
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.util.TestPorts
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A send that will never be resumed leaves nothing on the receiver; one the queue may resume keeps its part. */
class AbandonedSendTest {
    private lateinit var peerRoot: File
    private lateinit var local: File
    private lateinit var server: FileApexServer
    private lateinit var bridge: IrohStyleBridge
    private val client = FileApexClient(localDeviceId = { "self-test" })
    private val engine = MultiCopyBroadcastEngine(client)
    private val service = FileTransferService(client = client)

    @Before
    fun setUp() {
        peerRoot = File(System.getProperty("java.io.tmpdir"), "fileapex-abandon-peer-" + System.nanoTime()).also { it.mkdirs() }
        local = File(System.getProperty("java.io.tmpdir"), "fileapex-abandon-local-" + System.nanoTime()).also { it.mkdirs() }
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

    private fun bigSource(relative: String = "big.bin"): MultiCopySource.Local {
        val file = File(local, relative.substringAfterLast('/'))
        java.io.RandomAccessFile(file, "rw").use { it.setLength(BIG) }
        return MultiCopySource.Local(fileName = file.name, sizeBytes = BIG, absolutePath = file.absolutePath, relativeDestPath = relative)
    }

    private fun destination(relative: String = "big.bin") = MultiCopyDestination.RemoteDevice(
        deviceId = "device-a", deviceName = "Peer", host = "127.0.0.1", port = bridge.port,
        absolutePath = File(peerRoot, relative).absolutePath
    )

    private fun device() = MultiCopyDeviceOption(
        deviceId = "device-a", deviceName = "Peer", isLocal = false, host = "127.0.0.1", port = bridge.port,
        destinationRoot = peerRoot.absolutePath
    )

    private fun left() = peerRoot.walkTopDown().filter { it.isFile }.map { it.name }.toList()

    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(15_000) { while (!condition()) delay(5) }

    /** Each request still being written removes what it saved last, so the folder may fill once more for a moment. */
    private suspend fun staysEmpty() {
        waitUntil { left().isEmpty() }
        delay(1_000)
        assertEquals(emptyList<String>(), left())
    }

    private suspend fun cancelMidway(source: MultiCopySource.Local, relative: String, key: String?) = kotlinx.coroutines.coroutineScope {
        val send = async(Dispatchers.IO) { engine.broadcast(listOf(source), listOf(destination(relative)), transferKey = key) }
        waitUntil { left().isNotEmpty() || send.isCompleted }
        assertTrue("the send finished before it could be cancelled", !send.isCompleted)
        send.cancelAndJoin()
    }

    @Test
    fun aCancelledSendWithoutAQueueRowLeavesNothing() = runBlocking {
        cancelMidway(bigSource(), "big.bin", key = null)
        staysEmpty()
    }

    @Test
    fun aPausedQueueRowKeepsItsPart() = runBlocking {
        cancelMidway(bigSource(), "big.bin", key = "row-1")
        delay(500)
        assertTrue(left().isNotEmpty())
    }

    @Test
    fun discardingAQueueRowRemovesItsPartInsideAFolder() = runBlocking {
        val source = bigSource("Trip/big.bin")
        File(peerRoot, "Trip").mkdirs()
        cancelMidway(source, "Trip/big.bin", key = "row-1")
        service.discardPartialCopies(listOf(source), listOf(device()), "row-other")
        assertTrue(left().isNotEmpty())
        service.discardPartialCopies(listOf(source), listOf(device()), "row-1")
        staysEmpty()
    }

    /** The other device settled one file; the rest of the send must not notice. */
    @Test
    fun aFileThePeerSettledEndsAloneWithThePeersAnswer() = runBlocking {
        val sources = listOf(bigSource("one.bin"), bigSource("two.bin"))
        val sends = sources.map { source ->
            async(Dispatchers.IO) { engine.broadcast(listOf(source), listOf(destination(source.relativeDestPath)), transferKey = "row-1").single() }
        }
        waitUntil { TransferActivityGuard.activePeerTransfers().size == 2 || sends.any { it.isCompleted } }
        val keys = sources.map { TransferTransactionIds.forSend("row-1", it.relativeDestPath, "device-a") }
        fun settle(tx: String, status: PeerTransferStatus) =
            TransferActivityGuard.settlePeerTransfer(TransferActivityGuard.activePeerTransfers().single { it.transactionId == tx }.streamKey, status)

        settle(keys[0], PeerTransferStatus.Cancelled)
        val first = sends[0].await()
        assertEquals(setOf("device-a"), first.cancelledByReceiverDeviceIds)
        assertTrue("the other file was stopped too", !sends[1].isCompleted)
        assertTrue(!TransferActivityGuard.transferCancelRequested("row-1"))

        settle(keys[1], PeerTransferStatus.Completed)
        val second = sends[1].await()
        assertEquals(setOf("device-a"), second.succeededDeviceIds)
    }

    private companion object {
        const val BIG = 1_500L * 1024 * 1024
    }
}
