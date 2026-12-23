package com.fileapex.network

import com.fileapex.domain.pairing.PairingBeacon

internal actual object PairingBeaconTransport {
    actual fun sendBeaconOnce(beacon: PairingBeacon) {}

    actual fun startBroadcast(beacon: PairingBeacon) {}

    actual fun stopBroadcast() {}

    actual fun startListener(onBeacon: (PairingBeacon) -> Unit) {}

    actual fun stopListener() {}
}

actual internal fun pairingBeaconLog(message: String) {}
