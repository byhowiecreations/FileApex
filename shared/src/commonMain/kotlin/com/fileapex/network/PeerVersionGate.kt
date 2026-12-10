package com.fileapex.network

import com.fileapex.update.isRemoteVersionNewer

/** Owns the first build whose LAN key exchange is post-quantum only, and so the oldest peer this build serves. */
object PeerVersionGate {
    const val MINIMUM_VERSION = "0.22.1"

    /** True only for a version that parses and is older than the minimum; a blank or unparsable version is never refused on a guess. */
    fun requiresUpdate(peerVersion: String): Boolean =
        peerVersion.isNotBlank() && isRemoteVersionNewer(peerVersion, MINIMUM_VERSION)
}
