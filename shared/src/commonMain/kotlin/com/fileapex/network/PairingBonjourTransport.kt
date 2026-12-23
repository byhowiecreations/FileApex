package com.fileapex.network

import com.fileapex.domain.pairing.PairingBeacon

/**
 * The pairing advertisement over Bonjour/mDNS, next to the multicast beacon. A host advertises while its pairing
 * screen is open; a joiner browses while its join screen is open. [onFound] may be called from a background thread.
 */
internal expect object PairingBonjourTransport {
    fun advertise(beacon: PairingBeacon)
    fun stopAdvertise()
    fun startBrowse(onFound: (PairingBeacon) -> Unit, onLost: (deviceIdPrefix: String) -> Unit)
    fun stopBrowse()
}
