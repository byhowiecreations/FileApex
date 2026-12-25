package com.fileapex.security.tls

import com.fileapex.data.device.TlsPinEntry
import kotlin.concurrent.Volatile

/** Pin lookup backed by the pin store: active entries are paired peers, revoked ones are devices to be told so. Refreshed whenever the store changes. */
class RosterTlsPeerDirectory : TlsPeerDirectory {
    @Volatile
    private var byPin: Map<String, String> = emptyMap()

    @Volatile
    private var byRevokedPin: Map<String, String> = emptyMap()

    @Volatile
    private var classical: Set<String> = emptySet()

    fun refresh(entries: List<TlsPinEntry>) {
        val map = HashMap<String, String>()
        val revoked = HashMap<String, String>()
        for (entry in entries) {
            val target = if (entry.revoked) revoked else map
            if (entry.pin.isNotEmpty()) target[entry.pin] = entry.deviceId
            if (entry.alt.isNotEmpty()) target[entry.alt] = entry.deviceId
        }
        classical = entries.filter { it.classicalKeyExchange }.map { it.deviceId }.toSet()
        byPin = map
        byRevokedPin = revoked
    }

    override fun deviceIdForPin(pin: String): String? = byPin[pin.lowercase()]

    override fun revokedDeviceIdForPin(pin: String): String? = byRevokedPin[pin.lowercase()]

    override fun usesClassicalKeyExchange(deviceId: String): Boolean = deviceId in classical

    override val hasClassicalPeers: Boolean get() = classical.isNotEmpty()
}
