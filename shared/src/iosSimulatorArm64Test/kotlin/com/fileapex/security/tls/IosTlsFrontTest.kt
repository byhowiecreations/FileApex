@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.security.tls

import com.fileapex.applecrypto.FATlsConnection
import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.network.loopback.openLoopbackServer
import com.fileapex.security.crypto.sha256
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.crypto.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IosTlsFrontTest {
    private val serverLabel = "front-server"
    private val clientLabel = "front-client"
    private val strangerLabel = "front-stranger"

    @AfterTest fun cleanKeychain() {
        listOf(serverLabel, clientLabel, strangerLabel).forEach { FATlsIdentity.deleteWithLabel(it) }
    }

    private fun fresh(label: String): FATlsIdentity {
        FATlsIdentity.deleteWithLabel(label)
        return assertNotNull(FATlsIdentity.createWithLabel(label, 730))
    }

    private fun pinOf(identity: FATlsIdentity): String = sha256(identity.spki.toByteArray()).toHexString()

    private class Directory(val paired: Map<String, String> = emptyMap(), val revoked: Map<String, String> = emptyMap()) : TlsPeerDirectory {
        override fun deviceIdForPin(pin: String): String? = paired[pin]
        override fun revokedDeviceIdForPin(pin: String): String? = revoked[pin]
    }

    private fun clientTo(port: Int, identity: FATlsIdentity, server: FATlsIdentity) =
        FATlsConnection("127.0.0.1", port, identity) { it!!.toByteArray().contentEquals(server.spki.toByteArray()) }

    @Test fun pairedPeerReachesTheBridgeAndIsRegisteredBySourcePort() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val client = fresh(clientLabel)
        val bridge = openLoopbackServer(4)
        val front = IosTlsFront(server, Directory(paired = mapOf(pinOf(client) to "peer-1")), 0, bridge.port, { false }) { _, _ -> }
        val port = front.start()
        val bridged = async(Dispatchers.IO) {
            bridge.accept().use { connection ->
                val buffer = ByteArray(64)
                val count = connection.read(buffer)
                connection.write(buffer.copyOf(count).reversedArray())
                val peer = front.activePeers().single()
                assertEquals("peer-1", peer.deviceId)
                assertFalse(peer.pairingOnly)
                assertFalse(peer.revokedOnly)
                assertEquals(-1, connection.read(buffer))
            }
        }
        withContext(Dispatchers.IO) {
            val connection = clientTo(port, client, server)
            assertTrue(connection.connectWithTimeoutMs(5000), connection.failure)
            assertTrue(connection.sendData(byteArrayOf(1, 2, 3).toNSData()))
            assertEquals(listOf<Byte>(3, 2, 1), assertNotNull(connection.receiveMaxLength(64, 5000)).toByteArray().toList())
            connection.close()
        }
        bridged.await()
        front.stop()
        bridge.close()
    }

    @Test fun strangerKeyIsRejectedAndNothingReachesTheBridge() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val stranger = fresh(strangerLabel)
        val bridge = openLoopbackServer(4)
        val front = IosTlsFront(server, Directory(), 0, bridge.port, { false }) { _, _ -> }
        val port = front.start()
        withContext(Dispatchers.IO) {
            val connection = clientTo(port, stranger, server)
            val connected = connection.connectWithTimeoutMs(5000)
            assertTrue(!connected || connection.receiveMaxLength(16, 2000) == null)
            connection.close()
        }
        assertTrue(front.activePeers().isEmpty())
        front.stop()
        bridge.close()
    }

    @Test fun unpairedKeyIsLimitedToPairingWhileThePairingScreenIsOpen() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val newcomer = fresh(clientLabel)
        val bridge = openLoopbackServer(4)
        val front = IosTlsFront(server, Directory(), 0, bridge.port, { true }) { _, _ -> }
        val port = front.start()
        val bridged = async(Dispatchers.IO) {
            bridge.accept().use { connection ->
                connection.read(ByteArray(8))
                val peer = front.activePeers().single()
                assertTrue(peer.pairingOnly)
                assertEquals("", peer.deviceId)
            }
        }
        withContext(Dispatchers.IO) {
            val connection = clientTo(port, newcomer, server)
            assertTrue(connection.connectWithTimeoutMs(5000), connection.failure)
            assertTrue(connection.sendData(byteArrayOf(9).toNSData()))
            bridged.await()
            connection.close()
        }
        front.stop()
        bridge.close()
    }

    @Test fun revokedKeyCompletesTheHandshakeMarkedRevokedOnly() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val removed = fresh(clientLabel)
        val bridge = openLoopbackServer(4)
        val front = IosTlsFront(server, Directory(revoked = mapOf(pinOf(removed) to "old-peer")), 0, bridge.port, { false }) { _, _ -> }
        val port = front.start()
        val bridged = async(Dispatchers.IO) {
            bridge.accept().use { connection ->
                connection.read(ByteArray(8))
                val peer = front.activePeers().single()
                assertTrue(peer.revokedOnly)
                assertEquals("old-peer", peer.deviceId)
            }
        }
        withContext(Dispatchers.IO) {
            val connection = clientTo(port, removed, server)
            assertTrue(connection.connectWithTimeoutMs(5000), connection.failure)
            assertTrue(connection.sendData(byteArrayOf(9).toNSData()))
            bridged.await()
            connection.close()
        }
        front.stop()
        bridge.close()
    }

    @Test fun revalidateDropsAPeerThatIsNoLongerPinned() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val client = fresh(clientLabel)
        val bridge = openLoopbackServer(4)
        val directory = MutableDirectory(mutableMapOf(pinOf(client) to "peer-1"))
        val front = IosTlsFront(server, directory, 0, bridge.port, { false }) { _, _ -> }
        val port = front.start()
        val bridged = async(Dispatchers.IO) { bridge.accept().use { connection -> connection.read(ByteArray(8)); connection.read(ByteArray(8)) } }
        withContext(Dispatchers.IO) {
            val connection = clientTo(port, client, server)
            assertTrue(connection.connectWithTimeoutMs(5000), connection.failure)
            assertTrue(connection.sendData(byteArrayOf(1).toNSData()))
            while (front.activePeers().isEmpty()) platform.posix.usleep(20_000u)
            directory.paired.clear()
            front.revalidate()
            assertEquals(-1, bridged.await())
            connection.close()
        }
        front.stop()
        bridge.close()
    }

    private class MutableDirectory(val paired: MutableMap<String, String>) : TlsPeerDirectory {
        override fun deviceIdForPin(pin: String): String? = paired[pin]
    }
}
