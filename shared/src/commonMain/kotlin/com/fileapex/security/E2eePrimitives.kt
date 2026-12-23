package com.fileapex.security

/** The Curve25519 agreement and HKDF that both ends of an E2EE message must compute identically on every platform. */
internal expect object E2eePrimitives {
    fun x25519SharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray

    fun x25519PublicKey(privateKey: ByteArray): ByteArray

    /** A fresh clamped private key, 32 bytes. */
    fun x25519PrivateKey(): ByteArray

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray
}
