package com.fileapex.network

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.membership.PairSecretMessage
import com.fileapex.network.routes.PAIR_SECRET_PATH
import com.fileapex.network.routes.PUSH_ADDRESS_PATH
import com.fileapex.push.PushAddress
import com.fileapex.security.tls.PeerTlsRoute
import com.fileapex.security.tls.PeerTlsRoutes
import kotlinx.serialization.KSerializer

/** Carries what only one member may read: over the pinned TLS connection to that member or not at all. */
internal class PairSecretLink(
    private val http: FileApexClient,
    /** Where the member answers right now; null when it does not, or only through Iroh. */
    private val endpoint: suspend (PairedDeviceEntity) -> Pair<String, Int>?
) {
    private val peers = PeerExchange()

    inner class PinnedRoute(private val deviceId: String, private val host: String, private val port: Int) {
        suspend fun secret(message: PairSecretMessage): PairSecretMessage? = post(PAIR_SECRET_PATH, "pair secret", PairSecretMessage.serializer(), message)

        /** False when the member did not confirm it, such as a version that does not know push addresses. */
        suspend fun pushAddress(address: PushAddress): Boolean = post(PUSH_ADDRESS_PATH, "push address", PushAddress.serializer(), address) == address

        private suspend fun <T : Any> post(path: String, what: String, serializer: KSerializer<T>, message: T): T? {
            if (pinnedTo(deviceId, host, port) == null) return null
            return peers.answer(deviceId, what, okOnly = true, call = {
                http.boundPost(host, port, path, http.json.encodeToString(serializer, message), "application/json", FileApexClient.PEER_REQUEST_TIMEOUT_MS)
            }) { http.json.decodeFromString(serializer, it) }
        }
    }

    /** Runs [exchange] over the pinned route to [device]; null, with nothing sent, when there is none. */
    suspend fun <T : Any> over(device: PairedDeviceEntity, exchange: suspend (PinnedRoute) -> T): T? {
        val (host, port) = endpoint(device) ?: return null
        val route = pinnedTo(device.deviceId, host, port) ?: return null
        // The client falls back to plain HTTP where no route is listed, so the route may not disappear halfway. A tailnet pipe on this device is never dropped.
        val hold = if (host.trim() == LOOPBACK) null else PeerTlsRoutes.holdRoute(device.deviceId, route.pins, host, port, route.tlsPort, route.classicalKeyExchange)
        return try {
            exchange(PinnedRoute(device.deviceId, host, port))
        } finally {
            hold?.close()
        }
    }

    private fun pinnedTo(deviceId: String, host: String, port: Int): PeerTlsRoute? =
        PeerTlsRoutes.lookup(host, port)?.takeIf { it.deviceId == deviceId }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
    }
}
