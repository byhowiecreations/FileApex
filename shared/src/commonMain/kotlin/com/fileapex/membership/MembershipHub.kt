package com.fileapex.membership


import kotlin.concurrent.Volatile

/** The signing identity for the membership chain, published by the platform. Its key is not the TLS key. */
object ChainSigning {
    @Volatile
    var provider: () -> EventSigner? = { null }

    /** Replaces the device signing key; set by the platform that holds it. */
    @Volatile
    var renew: () -> Unit = {}

    /** The device's current and next signing keys for rotation; null where the platform holds none. */
    @Volatile
    var keys: () -> DeviceSigningKeys? = { null }
}

/** The running membership chain of this device: what the routes, the screens and the tick talk to. */
class MembershipHub(
    val chainLog: MembershipChainLog,
    val chainReplicator: ChainReplicator,
    val chainTick: ChainTick,
    /** The active devices of the old roster, this one included: who the chain may admit. */
    val chainRoster: suspend () -> Set<String>,
    /** Applies the walked chain to this device: pins into the pin store, a removal of this device into its self-wipe. */
    /** The joiner's old cluster ends because the user paired it into another one: everything of it except [keepId], the host, is let go. */
    private val replaceCluster: suspend (keepId: String) -> Unit = {},
    /** Marks a removal of this device that is already in the chain it just took as history. */
    private val acknowledgeHistory: suspend () -> Unit = {},
    /** The user just paired [peerId] in person with this device. */
    private val markPairedInPerson: suspend (peerId: String, chainSeq: Long) -> Unit = { _, _ -> },
    /** Runs once when the schedule starts: records this device's id, drops another cluster's records and rebuilds the roster from the chain. */
    val prepare: suspend () -> Unit = {},
    /** The id changes other devices asked this one to take; null where no such request can be answered. */
    val identityChanges: IdentityChangeInbox? = null,
    /** This device's id changed and the cluster does not hold the new one: asks a member to continue under it. Returns when answered or given up. */
    val continueUnderNewId: suspend () -> Unit = {},
    /** This device's chain state, shown to proven peers; null where no peer is talked to. */
    val chainState: ChainStateSource? = null,
    /** Reads the state peers show and decides which of them to ask; null where every peer is asked each tick. */
    val chainWatch: ChainStateWatch? = null,
    /** Commits and rotates this device's chain key; null where the platform holds no rotatable key. */
    val keyRotation: KeyRotation? = null,
    /** Replaces this device's mTLS key on schedule; null where the platform has none. */
    val tlsRotation: com.fileapex.security.tls.TlsKeyRotation? = null,
    /** Replaces this device's E2EE key on schedule and publishes it on the chain. */
    val e2eeSchedule: com.fileapex.security.E2eeKeySchedule? = null,
    /** Keeps the cloud record key equal on all active members; null where no peer is talked to. */
    val clusterKeySync: com.fileapex.cloud.seal.ClusterKeySync? = null,
    /** Agrees on a post-quantum secret with each member; null where this device's TLS is not post-quantum. */
    val pairSecrets: PairSecrets? = null,
    /** Replaces the cloud record key once every member can get it under a pair secret; null like [pairSecrets]. */
    val clusterKeyRenewal: com.fileapex.cloud.seal.ClusterKeyRenewal? = null,
    val applyChain: suspend () -> Unit
) {
    /** This device was the joiner of an in-person pairing with [hostId]: the host's cluster wins, then the normal join follows. */
    suspend fun onJoinedHost(hostId: String, tlsPin: String) {
        chainReplicator.joinClusterOf(hostId, beforeApply = acknowledgeHistory) { replaceCluster(hostId) }
        onPaired(hostId, tlsPin)
    }

    /** Pairing just finished with [peerId]: tick now so the join is admitted without waiting for the minute schedule. */
    suspend fun onPaired(peerId: String, tlsPin: String) {
        markPairedInPerson(peerId, chainLog.view().state.seq)
        chainTick.notePairedInPerson()
        applyChain()
        chainTick.tick(chainRoster() + peerId, setOf(peerId), tlsPin)
    }
}
