package com.fileapex.security.tls

import com.fileapex.security.crypto.constantTimeEquals
import com.fileapex.security.crypto.sha256

/** The pin format every platform shares: SHA-256 of the SubjectPublicKeyInfo, lowercase hex. */
object TlsPinFormat {
    private val FORMAT = Regex("[0-9a-f]{64}")

    fun isValid(pin: String): Boolean = FORMAT.matches(pin.lowercase())

    fun ofSpki(spki: ByteArray): String = sha256(spki).toHexString()

    /** Pins are only ever logged truncated. */
    fun forLog(pin: String): String = pin.take(8)

    fun matches(expected: String, actual: String): Boolean =
        constantTimeEquals(expected.lowercase().encodeToByteArray(), actual.lowercase().encodeToByteArray())
}
