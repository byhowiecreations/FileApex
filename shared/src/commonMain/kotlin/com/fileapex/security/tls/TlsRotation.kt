package com.fileapex.security.tls

import com.fileapex.util.Base64Std
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.fileapex.security.crypto.EcdsaP256
import com.fileapex.security.crypto.EcdsaP256Signer
import com.fileapex.security.crypto.sha256
import com.fileapex.util.cancellableCatching

/**
 * A device that replaces its TLS key signs the new pin with the old key. A peer that pinned the old key can then accept
 * the new one without asking anyone: only the holder of the old key can have written the proof.
 */
@Serializable
data class TlsRotationProof(
    /** SubjectPublicKeyInfo of the key being replaced, base64. Its SHA-256 is the pin peers stored. */
    val oldPublicKey: String,
    val newPin: String,
    val issuedAtEpochMs: Long,
    val signature: String
)

object TlsRotation {
    const val MAX_AGE_MS = 90L * 24 * 60 * 60 * 1000
    private val json = Json { ignoreUnknownKeys = true }

    fun sign(oldKey: EcdsaP256Signer, newPin: String, nowMs: Long): TlsRotationProof =
        TlsRotationProof(
            oldPublicKey = Base64Std.encode(oldKey.spki),
            newPin = newPin.lowercase(),
            issuedAtEpochMs = nowMs,
            signature = Base64Std.encode(oldKey.sign(message(newPin, nowMs)))
        )

    /** True when [proof] was signed by the key behind one of [storedPins] and names exactly [newPin]. */
    fun verify(proof: TlsRotationProof?, storedPins: Set<String>, newPin: String, nowMs: Long): Boolean {
        proof ?: return false
        if (!TlsPinFormat.isValid(proof.newPin) || !proof.newPin.equals(newPin, ignoreCase = true)) return false
        if (nowMs - proof.issuedAtEpochMs > MAX_AGE_MS || proof.issuedAtEpochMs - nowMs > TlsPinAnnouncements.MAX_SKEW_MS) return false
        return cancellableCatching("TlsRotation: Base64.decode") {
            val encoded = Base64Std.decode(proof.oldPublicKey)
            val oldPin = sha256(encoded).toHexString()
            if (storedPins.none { it.isNotEmpty() && it.equals(oldPin, ignoreCase = true) }) return false
            EcdsaP256.verify(encoded, message(proof.newPin, proof.issuedAtEpochMs), Base64Std.decode(proof.signature))
        }.getOrDefault(false)
    }

    fun encode(proof: TlsRotationProof): String = json.encodeToString(TlsRotationProof.serializer(), proof)

    fun decode(text: String): TlsRotationProof? =
        if (text.isBlank()) null else cancellableCatching("decoding the TLS rotation proof") { json.decodeFromString(TlsRotationProof.serializer(), text) }.getOrNull()

    private fun message(newPin: String, issuedAt: Long) = "fileapex-tls-rotation-v1|${newPin.lowercase()}|$issuedAt".encodeToByteArray()
}
