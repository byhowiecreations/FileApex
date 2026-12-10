package com.fileapex.security.tls

/**
 * Replaces this device's mTLS key every [INTERVAL_MS]. A device that was offline rotates once when it returns. The pin
 * that results reaches the cluster through the signed `TLS_PIN` record the chain tick already writes, and through the
 * rotation proof the old key signed for peers that have not synced yet.
 */
class TlsKeyRotation(
    private val isMember: suspend () -> Boolean,
    /** True when every active member can read key records, so older builds are never cut off by a pin they cannot follow. */
    private val gateOpen: suspend () -> Boolean,
    private val lastRotationAt: suspend () -> Long?,
    private val noteRotation: suspend (Long) -> Unit,
    /** Builds, saves and serves the new key; throws when it could not, and the old key then stays. */
    private val rotate: suspend () -> Unit,
    private val now: () -> Long
) {
    enum class Outcome { NOT_A_MEMBER, WAITING, NOT_DUE, ROTATED }

    suspend fun tick(): Outcome {
        if (!isMember()) return Outcome.NOT_A_MEMBER
        if (!gateOpen()) return Outcome.WAITING
        val last = lastRotationAt() ?: return Outcome.NOT_DUE.also { noteRotation(now()) }
        if (now() - last < INTERVAL_MS) return Outcome.NOT_DUE
        rotate()
        noteRotation(now())
        return Outcome.ROTATED
    }

    companion object {
        const val INTERVAL_MS = 90L * 24 * 60 * 60 * 1000
    }
}
