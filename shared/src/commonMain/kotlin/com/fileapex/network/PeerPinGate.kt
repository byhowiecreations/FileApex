package com.fileapex.network

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.security.crypto.Sha256Digest
import com.fileapex.security.crypto.constantTimeEquals
import com.fileapex.security.crypto.sha256

/**
 * The one place the Browse PIN is judged. The PIN is always compared in constant time. When the owner has turned the
 * lockout on, a peer that gets it wrong [limit] times inside [windowMs] is refused outright, even with the right PIN,
 * until the window has passed. Changing the PIN, or turning the lockout off, lifts every lockout. A request that carries
 * no PIN is not a guess: it is how a client learns that one is needed.
 */
internal class PeerPinGate(limit: Int = 5, windowMs: Long = 5 * 60_000L) {
    private val monitor = Lock()
    enum class Verdict { Accepted, Required, Locked }

    private val failures = AuthFailureThrottle(limit, windowMs)
    private var lockoutBasis: String? = null

    fun check(required: Boolean, lockoutEnabled: Boolean, expected: String, provided: String, peerKey: String, nowMs: Long): Verdict {
        if (!required) return Verdict.Accepted
        forgetWhenBasisChanged(if (lockoutEnabled) digestHex(expected) else null)
        if (lockoutEnabled && failures.isLimited(peerKey, nowMs)) return Verdict.Locked
        if (expected.isBlank() || provided.isEmpty()) return Verdict.Required
        if (sameSecret(provided, expected)) {
            failures.clear(peerKey)
            return Verdict.Accepted
        }
        if (lockoutEnabled) {
            failures.hitAndCheck(peerKey, nowMs)
            failures.clearIdle(nowMs)
        }
        return Verdict.Required
    }

    private fun forgetWhenBasisChanged(basis: String?) {
        monitor.withLock {
            if (basis == lockoutBasis) return
            failures.clearAll()
            lockoutBasis = basis
        }
    }

    private fun digestHex(value: String): String =
        sha256(value.encodeToByteArray()).toHexString()

    private fun sameSecret(a: String, b: String): Boolean {
        return constantTimeEquals(sha256(a.encodeToByteArray()), sha256(b.encodeToByteArray()))
    }
}
