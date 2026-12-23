@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FABonjourAdvertiser
import com.fileapex.platform.LocalNetworkAccess
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi

/** Registers the share server's port with Bonjour; the server itself is not touched. */
actual object FileApexMdnsAdvertiser {
    private val advertiser = FABonjourAdvertiser().apply { onReply = LocalNetworkAccess::report }

    actual fun start(port: Int, deviceId: String) {
        if (!advertiser.startWithName(FileApexMdns.serviceNameFor(deviceId), FileApexMdns.SERVICE_TYPE.removeSuffix("."), port, emptyMap<Any?, Any?>())) {
            println("Bonjour: advertising failed")
        }
    }

    actual fun stop(fast: Boolean) = advertiser.stop()
}
