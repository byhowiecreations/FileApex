package com.fileapex.platform

import com.fileapex.util.cancellableCatching

/**
 * Bonjour browsing done by the native tray library. Finder and Dock Local Network permission applies to it, not to
 * Java sockets, and the system daemon owns mDNS on macOS. No-op on other systems.
 */
internal object DesktopMacLanDiscovery {
    // Strong refs, JNA discards unretained callback proxies and native calls become no-ops.
    @Volatile
    private var peerCallback: LanPeerCallback? = null
    @Volatile
    private var peerListener: ((String, Int, String?) -> Unit)? = null
    @Volatile
    private var pairingCallback: PairingServiceCallback? = null

    fun setPeerListener(listener: ((host: String, port: Int, serviceName: String?) -> Unit)?) {
        if (!DesktopPlatformPaths.isMacOs()) return
        peerListener = listener
        if (listener == null) {
            cancellableCatching("DesktopMacLanDiscovery setPeerListener") { DesktopMacTrayBridge.native?.fileapex_lan_set_peer_callback(null) }
            peerCallback = null
            return
        }
        val lib = DesktopMacTrayBridge.native ?: return
        val callback = LanPeerCallback { hostPtr, port, namePtr ->
            val host = hostPtr?.getString(0).orEmpty()
            val name = namePtr?.getString(0)
            if (host.isNotBlank() && port > 0) {
                peerListener?.invoke(host, port, name)
            }
        }
        peerCallback = callback
        lib.fileapex_lan_set_peer_callback(callback)
    }

    /** [onFound] gets the resolved address and the TXT record as JSON, [onLost] the service name. */
    fun setPairingListener(
        onFound: ((host: String, port: Int, serviceName: String, txtJson: String) -> Unit)?,
        onLost: ((serviceName: String) -> Unit)? = null
    ) {
        if (!DesktopPlatformPaths.isMacOs()) return
        if (onFound == null) {
            cancellableCatching("DesktopMacLanDiscovery setPairingListener") { DesktopMacTrayBridge.native?.fileapex_lan_set_pairing_callback(null) }
            pairingCallback = null
            return
        }
        val lib = DesktopMacTrayBridge.native ?: return
        val callback = PairingServiceCallback { event, hostPtr, port, namePtr, txtPtr ->
            val name = namePtr?.getString(0).orEmpty()
            if (name.isEmpty()) return@PairingServiceCallback
            when (event) {
                1 -> {
                    val host = hostPtr?.getString(0).orEmpty()
                    if (host.isNotBlank() && port > 0) onFound(host, port, name, txtPtr?.getString(0).orEmpty())
                }
                2 -> onLost?.invoke(name)
            }
        }
        pairingCallback = callback
        lib.fileapex_lan_set_pairing_callback(callback)
    }
}
