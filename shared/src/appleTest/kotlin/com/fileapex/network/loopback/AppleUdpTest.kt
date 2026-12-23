package com.fileapex.network.loopback

import com.fileapex.network.sendUdp
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppleUdpTest {
    @Test fun everyPayloadArrivesAsItsOwnDatagram() {
        UdpReceiver.open(0).use { receiver ->
            sendUdp("127.0.0.1", receiver.port, listOf("one".encodeToByteArray(), "two-two".encodeToByteArray()))
            assertContentEquals("one".encodeToByteArray(), receiver.receive(2_000)?.bytes)
            assertContentEquals("two-two".encodeToByteArray(), receiver.receive(2_000)?.bytes)
        }
    }

    @Test fun theReceiverReportsWhoSentAndTimesOutWhenQuiet() {
        UdpReceiver.open(0).use { receiver ->
            assertNull(receiver.receive(100))
            sendUdp("127.0.0.1", receiver.port, listOf(byteArrayOf(1)))
            assertEquals("127.0.0.1", receiver.receive(2_000)?.fromHost)
        }
    }

    @Test fun aHostThatIsNotAnIpv4AddressIsRefused() {
        assertFailsWith<kotlinx.io.IOException> { sendUdp("not-an-address", 9, listOf(byteArrayOf(1))) }
    }

    @Test fun closingTwiceIsHarmless() {
        val receiver = UdpReceiver.open(0)
        receiver.close()
        receiver.close()
    }
}
