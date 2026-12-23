package com.fileapex.platform

import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformShimsTest {
    @Test fun failureClassesAreToldApart() {
        assertTrue(isSocketTimeout(SocketTimeoutException()))
        assertFalse(isSocketTimeout(ConnectException()))
        assertTrue(isPeerUnreachable(ConnectException()))
        assertTrue(isPeerUnreachable(UnknownHostException()))
        assertFalse(isPeerUnreachable(SocketTimeoutException()))
        assertTrue(isFileAccessFailure(NoSuchFileException("x")))
        assertTrue(isFileAccessFailure(AccessDeniedException("x")))
        assertFalse(isFileAccessFailure(java.io.IOException()))
    }

    @Test fun contentTypesComeFromTheName() {
        assertEquals("image/png", guessContentTypeFromName("photo.png"))
        assertNull(guessContentTypeFromName("noextension"))
    }

    @Test fun weakRefHoldsAValueUntilItIsDropped() {
        val value = Any()
        val ref = WeakRef(value)
        assertTrue(ref.get() === value)
    }

    @Test fun sendUdpDeliversEachPayloadAsOneDatagram() {
        DatagramSocket(0, java.net.InetAddress.getLoopbackAddress()).use { receiver ->
            receiver.soTimeout = 2_000
            com.fileapex.network.sendUdp("127.0.0.1", receiver.localPort, listOf(byteArrayOf(1, 2), byteArrayOf(3)))
            val packet = DatagramPacket(ByteArray(16), 16)
            receiver.receive(packet)
            assertEquals(2, packet.length)
            receiver.receive(packet)
            assertEquals(1, packet.length)
        }
    }
}
