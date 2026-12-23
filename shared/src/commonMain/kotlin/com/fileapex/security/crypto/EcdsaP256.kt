package com.fileapex.security.crypto

/**
 * ECDSA over an EC public key with SHA-256 (the P-256 keys of the TLS and signing identities). Public keys travel as
 * SubjectPublicKeyInfo DER and signatures as DER, exactly as the chain and the TLS rotation proof store them.
 */
object EcdsaP256 {
    /** True only when [signature] is a valid signature of [message] by [spki]; any malformed input is false, never an exception. */
    fun verify(spki: ByteArray, message: ByteArray, signature: ByteArray): Boolean = platformEcdsaVerify(spki, message, signature)

    /** True when [spki] parses as an EC public key on the 256 bit curve. */
    fun isP256Spki(spki: ByteArray): Boolean = platformIsP256Spki(spki)
}

/** Signs as one key. The private key stays inside the implementation; [spki] is its public key. */
interface EcdsaP256Signer {
    val spki: ByteArray
    fun sign(message: ByteArray): ByteArray
}

internal expect fun platformEcdsaVerify(spki: ByteArray, message: ByteArray, signature: ByteArray): Boolean

internal expect fun platformIsP256Spki(spki: ByteArray): Boolean
