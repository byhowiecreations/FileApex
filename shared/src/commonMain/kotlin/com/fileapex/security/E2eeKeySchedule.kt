package com.fileapex.security

/**
 * Replaces this device's E2EE key every [INTERVAL_MS] and keeps the chain told about it. The key's id binding stays (the
 * id keeps naming this device), so a peer takes the new key only through the signed `E2EE_KEY` record.
 */
class E2eeKeySchedule(
    private val isMember: suspend () -> Boolean,
    /** True when every active member can read key records. */
    private val gateOpen: suspend () -> Boolean,
    private val lastRotationAt: suspend () -> Long?,
    private val noteRotation: suspend (Long) -> Unit,
    private val localKey: suspend () -> String,
    /** True while the local key is still the one the device id was derived from; the chain needs no record for it. */
    private val isOriginalKey: suspend (String) -> Boolean,
    /** The key the chain holds for this device, null when none was published. */
    private val publishedKey: suspend () -> String?,
    /** Creates and saves the new key, returns its public half; throws when it could not be saved. */
    private val rotate: suspend () -> String,
    /** Writes the chain record for [key]; true when the chain took it. */
    private val publish: suspend (String) -> Boolean,
    private val now: () -> Long
) {
    enum class Outcome { NOT_A_MEMBER, WAITING, NOT_DUE, PUBLISHED, ROTATED }

    suspend fun tick(): Outcome {
        if (!isMember()) return Outcome.NOT_A_MEMBER
        if (!gateOpen()) return Outcome.WAITING
        val local = localKey()
        if (!isOriginalKey(local) && publishedKey() != local) {
            publish(local)
            return Outcome.PUBLISHED
        }
        val last = lastRotationAt() ?: return Outcome.NOT_DUE.also { noteRotation(now()) }
        if (now() - last < INTERVAL_MS) return Outcome.NOT_DUE
        val fresh = rotate()
        noteRotation(now())
        publish(fresh)
        return Outcome.ROTATED
    }

    companion object {
        const val INTERVAL_MS = 90L * 24 * 60 * 60 * 1000
    }
}
