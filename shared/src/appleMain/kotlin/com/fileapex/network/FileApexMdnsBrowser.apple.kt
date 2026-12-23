@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FABonjourBrowser
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi

/** Event driven: Bonjour calls back when a device appears; nothing polls. */
actual object FileApexMdnsBrowser {
    private val lock = Lock()
    private var browser: FABonjourBrowser? = null
    private var listener: ((host: String, port: Int, hintedDeviceId: String?) -> Unit)? = null

    actual fun start(onPeerDiscovered: (host: String, port: Int, hintedDeviceId: String?) -> Unit) = lock.withLock {
        browser?.stop()
        listener = onPeerDiscovered
        val created = FABonjourBrowser(
            onFound = { host, port, name, _ -> if (host != null && name != null) onPeerDiscovered(host, port, FileApexMdns.deviceIdFromServiceName(name)) },
            onLost = {}
        )
        if (!created.startWithType(FileApexMdns.SERVICE_TYPE.removeSuffix("."))) println("Bonjour: browsing failed")
        browser = created
    }

    actual fun stop(fast: Boolean) = lock.withLock {
        browser?.stop()
        browser = null
        listener = null
    }

    /** A browse that is restarted reports every device that is on the network now. */
    actual fun requestProbe() {
        val callback = lock.withLock { listener } ?: return
        start(callback)
    }
}
