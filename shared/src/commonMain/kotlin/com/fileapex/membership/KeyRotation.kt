package com.fileapex.membership

/** The key a rotation will switch to, and the hash of the one after it that the rotation record commits to. */
class StagedRotation(val newPublicKey: String, val afterHash: String)

/** The signing keys of this device as the rotation sees them. The next key is sealed on the device; nothing here hands out a secret. */
interface DeviceSigningKeys {
    fun signer(deviceId: String): EventSigner

    /** The SHA-256 of the key a rotation will switch to; that key is made now when none exists yet. */
    fun nextKeyHash(): String

    /** First step: the key to switch to and the hash of the one after it. Repeating it changes nothing. */
    fun stageRotation(): StagedRotation

    /** Last step, once the chain holds the new key: it becomes the current key. */
    fun completeRotation()

    /** Finishes a rotation that stopped between its steps when the chain already shows [chainKey] as this device's key. */
    fun reconcile(chainKey: String)
}

/**
 * Keeps this device's chain key fresh: commits the next key as soon as the whole cluster can read such records, moves
 * a P-256 key to Ed25519 once, and rotates every [INTERVAL_MS]. A device that was offline rotates when it returns.
 */
class KeyRotation(
    private val selfId: String,
    private val log: MembershipChainLog,
    private val keys: DeviceSigningKeys,
    /** True when every active member of the cluster can read key records. */
    private val gateOpen: suspend () -> Boolean,
    private val lastRotationAt: suspend () -> Long?,
    private val noteRotation: suspend (Long) -> Unit,
    /** Tells the other members a record was written. */
    private val announce: suspend () -> Unit,
    private val now: () -> Long
) {
    enum class Outcome { NOT_A_MEMBER, WAITING, COMMITTED, ROTATED, NOT_DUE, REFUSED }

    suspend fun tick(): Outcome {
        val member = log.view().state.member(selfId)?.takeIf { it.active } ?: return Outcome.NOT_A_MEMBER
        keys.reconcile(member.key)
        if (!gateOpen()) return Outcome.WAITING
        if (member.nextKeyHash.isEmpty()) return commit()
        val onOldAlgorithm = MembershipKeys.algorithmOf(member.key) != KeyAlgorithm.ED25519
        if (!onOldAlgorithm && !intervalPassed()) return Outcome.NOT_DUE
        return rotate()
    }

    private suspend fun intervalPassed(): Boolean {
        val last = lastRotationAt() ?: return false.also { noteRotation(now()) }
        return now() - last >= INTERVAL_MS
    }

    private suspend fun commit(): Outcome {
        val verdict = log.append(
            keys.signer(selfId), RecordKind.KEY_COMMIT, selfId, "", "", MembershipReason.KEY_COMMIT, nextKeyHash = keys.nextKeyHash()
        )
        if (verdict !is ChainVerdict.Accepted) return Outcome.REFUSED
        announce()
        return Outcome.COMMITTED
    }

    private suspend fun rotate(): Outcome {
        val staged = keys.stageRotation()
        val verdict = log.append(
            keys.signer(selfId), RecordKind.KEY_ROTATE, selfId, staged.newPublicKey, "", MembershipReason.KEY_ROTATE, nextKeyHash = staged.afterHash
        )
        if (verdict !is ChainVerdict.Accepted) return Outcome.REFUSED
        keys.completeRotation()
        noteRotation(now())
        announce()
        return Outcome.ROTATED
    }

    companion object {
        const val INTERVAL_MS = 90L * 24 * 60 * 60 * 1000
    }
}

/** Builds older than 0.22.1 cannot read key records, so none is written while one of them is in the cluster. */
object KeyRecordGate {
    private val VERSION = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)")

    fun reads(version: String): Boolean {
        val match = VERSION.find(version.trim()) ?: return false
        val (major, minor, patch) = match.destructured
        return compareValuesBy(Triple(major.toInt(), minor.toInt(), patch.toInt()), Triple(0, 22, 1), { it.first }, { it.second }, { it.third }) >= 0
    }

    fun open(selfId: String, activeIds: Set<String>, versionOf: (String) -> String): Boolean =
        activeIds.filter { it != selfId }.all { reads(versionOf(it)) }
}
