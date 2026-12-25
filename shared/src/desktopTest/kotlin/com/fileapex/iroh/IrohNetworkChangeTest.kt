package com.fileapex.iroh

import com.fileapex.drop.GuestDropIrohEndpoint
import com.fileapex.friends.FriendsIrohEndpoint
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointId
import computer.iroh.Incoming
import computer.iroh.NoHandle
import computer.iroh.SecretKey
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Android does not report network changes to native code, so the app has to tell each open Iroh endpoint. */
class IrohNetworkChangeTest {
    private class RecordingEndpoint : Endpoint(NoHandle) {
        private val key: EndpointId = SecretKey.generate().public()
        val told = Channel<Unit>(Channel.UNLIMITED)
        override fun id(): EndpointId = key
        override fun addr(): EndpointAddr = EndpointAddr(key, null, emptyList())
        override suspend fun acceptNext(): Incoming? = awaitCancellation()
        override suspend fun networkChange() { told.send(Unit) }
        override suspend fun shutdown() = Unit
    }

    /** Announced until heard: a listener subscribes on its own coroutine, a moment after the endpoint is made. */
    private suspend fun RecordingEndpoint.hears() = withTimeoutOrNull(5_000) {
        while (withTimeoutOrNull(50) { told.receive() } == null) IrohNetworkChange.announce()
    }

    private fun check(open: (Endpoint) -> suspend () -> Unit) = runBlocking {
        val endpoint = RecordingEndpoint()
        val close = open(endpoint)
        assertNotNull("an open endpoint is not told", endpoint.hears())
        withTimeout(5_000) { close() }
        while (endpoint.told.tryReceive().isSuccess) Unit
        IrohNetworkChange.announce()
        assertNull("a closed endpoint is still told", withTimeoutOrNull(300) { endpoint.told.receive() })
    }

    @Test fun thePairedDeviceEndpointIsTold() = check { IrohEndpointLink(it, true, null)::close }

    @Test fun theFriendsEndpointIsTold() = check { FriendsIrohEndpoint(it, false) { false }::close }

    @Test fun theGuestDropEndpointIsTold() = check { GuestDropIrohEndpoint(it, 1_000)::close }

    @Test fun aRealEndpointStillWorksAfterANetworkChange() = runBlocking {
        val a = IrohEndpointLink.bind(bindAddr = "127.0.0.1:0", relay = false)
        val b = IrohEndpointLink.bind(bindAddr = "127.0.0.1:0", relay = false)
        try {
            val bId = a.addPeer(b.address())
            IrohNetworkChange.announce()
            a.connect(bId)
            assertNotNull(a.pathKind(bId))
        } finally {
            a.close()
            b.close()
        }
    }
}
