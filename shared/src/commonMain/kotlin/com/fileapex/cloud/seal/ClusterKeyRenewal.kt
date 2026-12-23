package com.fileapex.cloud.seal

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.isDockerNode
import com.fileapex.membership.ChainState

/**
 * Replaces the cloud record key once every member can receive it under a pair secret: the one in use may have been
 * recorded while it was sent with a classical lock. Only the member with the lowest id does it, so one key is made. A
 * Docker node uses no record key and is not waited for.
 */
class ClusterKeyRenewal(
    private val selfId: String,
    private val chain: suspend () -> ChainState,
    private val devices: suspend () -> List<PairedDeviceEntity>,
    /** True once that member is known to use a pair secret with this device. */
    private val agreed: suspend (String) -> Boolean
) {
    suspend fun check() {
        val key = ClusterRecordKeys.current() ?: return
        if (key.postQuantum) return
        val state = chain()
        val nodes = devices().filter { it.isDockerNode() }.map { it.deviceId }.toSet()
        val members = state.activeIds().filterNot { it in nodes }
        val others = members.filter { it != selfId }
        if (selfId != members.minOrNull() || others.isEmpty() || !others.all { agreed(it) }) return
        ClusterRecordKeys.protect(state.seq)
        println("ClusterKeyRenewal: every member has a pair secret, the cloud record key was replaced")
    }
}
