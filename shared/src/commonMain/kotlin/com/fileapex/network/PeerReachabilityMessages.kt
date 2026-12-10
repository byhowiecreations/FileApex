package com.fileapex.network

import com.fileapex.i18n.AppI18n

/**
 * User-facing copy when direct LAN is unavailable, shared across transfer, navigation,
 * and Device Details entry points.
 */
object PeerReachabilityMessages {

    fun localWifiRequired(): String = AppI18n.t("local_wifi_required")

    /** An older build looks offline from here because its handshake is refused, so say what to do instead. An unknown or unparsable version keeps the plain message. */
    fun peerOffline(deviceName: String, peerAppVersion: String): String =
        if (PeerVersionGate.requiresUpdate(peerAppVersion)) {
            AppI18n.t("peer_update_required", deviceName)
        } else {
            AppI18n.t("unable_to_reach_device")
        }

    fun peerOffline(): String = AppI18n.t("unable_to_reach_device")
}
