@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FABonjourAdvertiser
import com.fileapex.applecrypto.FABonjourBrowser
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.domain.pairing.PairingBeacon
import com.fileapex.domain.pairing.PairingBonjour
import com.fileapex.platform.LocalNetworkAccess
import com.fileapex.util.TimeUtils
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi

internal actual object PairingBonjourTransport {
    private val lock = Lock()
    private var advertiser: FABonjourAdvertiser? = null
    private var browser: FABonjourBrowser? = null

    actual fun advertise(beacon: PairingBeacon) = lock.withLock {
        advertiser?.stop()
        val created = FABonjourAdvertiser().apply { onReply = LocalNetworkAccess::report }
        val registered = created.startWithName(
            PairingBonjour.serviceNameFor(beacon.deviceId),
            PairingBonjour.SERVICE_TYPE.removeSuffix("."),
            beacon.port,
            PairingBonjour.txtFor(beacon).mapKeys<String, String, Any?> { it.key }
        )
        if (!registered) println("PairingBonjourTransport: advertising failed")
        advertiser = created
    }

    actual fun stopAdvertise() = lock.withLock {
        advertiser?.stop()
        advertiser = null
    }

    actual fun startBrowse(onFound: (PairingBeacon) -> Unit, onLost: (deviceIdPrefix: String) -> Unit) = lock.withLock {
        browser?.stop()
        val created = FABonjourBrowser(
            onFound = { host, port, _, txt ->
                val fields = txt?.entries?.associate { (key, value) -> key.toString() to value.toString() }.orEmpty()
                if (host != null) PairingBonjour.beaconFrom(host, port, fields, TimeUtils.now())?.let(onFound)
            },
            onLost = { name -> PairingBonjour.deviceIdFromServiceName(name)?.let(onLost) }
        )
        if (!created.startWithType(PairingBonjour.SERVICE_TYPE.removeSuffix("."))) println("PairingBonjourTransport: browsing failed")
        browser = created
    }

    actual fun stopBrowse() = lock.withLock {
        browser?.stop()
        browser = null
    }
}
