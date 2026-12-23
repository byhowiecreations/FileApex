@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.security.tls

import com.fileapex.applecrypto.FATlsConnection
import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.applecrypto.FATlsListener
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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real Keychain and Network.framework, so these run on the simulator only. */
class AppleTlsTransportTest {
    private val serverLabel = "test-server"
    private val clientLabel = "test-client"

    @AfterTest fun cleanKeychain() {
        FATlsIdentity.deleteWithLabel(serverLabel)
        FATlsIdentity.deleteWithLabel(clientLabel)
    }

    private fun fresh(label: String): FATlsIdentity {
        FATlsIdentity.deleteWithLabel(label)
        return assertNotNull(FATlsIdentity.createWithLabel(label, 730))
    }

    private fun spkiOf(identity: FATlsIdentity): ByteArray = run { identity.spki.toByteArray() }

    @Test fun identityHasAP256SpkiSurvivesReloadAndKeepsItsPinAcrossReissue() {
        val identity = fresh(serverLabel)
        val spki = spkiOf(identity)
        assertEquals(91, spki.size)
        assertEquals(0x30, spki[0].toInt())
        val reloaded = assertNotNull(FATlsIdentity.loadWithLabel(serverLabel))
        assertContentEquals(spki, spkiOf(reloaded))
        val reissued = assertNotNull(FATlsIdentity.reissueWithLabel(serverLabel, 730))
        assertContentEquals(spki, spkiOf(reissued))
        assertTrue(FATlsIdentity.deleteWithLabel(serverLabel))
        assertNull(FATlsIdentity.loadWithLabel(serverLabel))
        assertNull(FATlsIdentity.createWithLabel(clientLabel, 1)?.let { FATlsIdentity.createWithLabel(clientLabel, 1) })
    }

    @Test fun mutualTlsEchoesWhenBothSidesPassTheirPinCheck() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val client = fresh(clientLabel)
        val serverPin = spkiOf(server).toList()
        val clientPin = spkiOf(client).toList()
        val listener = FATlsListener(server, 0) { run { it!!.toByteArray().toList() == clientPin } }
        assertTrue(listener.start(), listener.failure)
        val echo = async(Dispatchers.IO) {
            val connection = assertNotNull(listener.acceptWithTimeoutMs(5000))
            assertContentEquals(clientPin, run { connection.peerSpki!!.toByteArray() }.toList())
            val data = assertNotNull(connection.receiveMaxLength(1024, 5000))
            connection.sendData(data)
            connection.close()
        }
        withContext(Dispatchers.IO) {
            val connection = FATlsConnection("127.0.0.1", listener.port, client) { run { it!!.toByteArray().toList() == serverPin } }
            assertTrue(connection.connectWithTimeoutMs(5000), connection.failure)
            assertTrue(connection.sendData(run { "hello".encodeToByteArray().toNSData() }))
            val reply = assertNotNull(connection.receiveMaxLength(1024, 5000))
            assertEquals("hello", run { reply.toByteArray() }.decodeToString())
            val end = connection.receiveMaxLength(1024, 5000)
            assertEquals(0, assertNotNull(end, connection.failure).length.toInt())
            connection.close()
        }
        echo.await()
        listener.close()
    }

    @Test fun clientRefusesAServerWhoseKeyIsNotPinned() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val client = fresh(clientLabel)
        val listener = FATlsListener(server, 0) { true }
        assertTrue(listener.start(), listener.failure)
        withContext(Dispatchers.IO) {
            val connection = FATlsConnection("127.0.0.1", listener.port, client) { false }
            assertFalse(connection.connectWithTimeoutMs(5000))
            connection.close()
        }
        listener.close()
    }

    @Test fun serverDropsAClientWhoseKeyIsNotPinned() = runBlocking<Unit> {
        val server = fresh(serverLabel)
        val client = fresh(clientLabel)
        val listener = FATlsListener(server, 0) { false }
        assertTrue(listener.start(), listener.failure)
        withContext(Dispatchers.IO) {
            val connection = FATlsConnection("127.0.0.1", listener.port, client) { true }
            val connected = connection.connectWithTimeoutMs(5000)
            val data = if (connected) connection.receiveMaxLength(16, 3000) else null
            assertTrue(!connected || data == null, "a rejected client must not get a usable connection")
            connection.close()
        }
        assertNull(listener.acceptWithTimeoutMs(500))
        listener.close()
    }
}
