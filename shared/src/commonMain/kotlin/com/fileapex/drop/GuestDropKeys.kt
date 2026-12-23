package com.fileapex.drop

import com.fileapex.security.crypto.hmacSha256

/**
 * The guest's endpoint key is derived from the link secret, so the sender can list the guest's endpoint ids with the drop relay
 * before anyone opens the link. The browser derives the same keys (`native/dropweb/src/guestkey.rs`); both are tested against
 * the same vectors, computed with an independent HKDF and RFC 8032 arithmetic.
 */
object GuestDropKeys {
    /** How many guest keys one link has; the page picks one at random so two visitors do not share an id. */
    const val COUNT = 2

    private val SALT = "fileapex-drop-guest-v1".encodeToByteArray()

    /** HKDF-SHA256 of the secret (RFC 5869, one 32-byte block): the Ed25519 seed of guest key [index]. */
    fun seed(secret: String, index: Int): ByteArray {
        require(index >= 0) { "negative guest key index" }
        val prk = hmacSha256(SALT, secret.encodeToByteArray())
        return hmacSha256(prk, "guest-key-$index".encodeToByteArray() + byteArrayOf(1))
    }

    /** The 64 lowercase hex characters an endpoint with this Ed25519 seed connects as. */
    fun endpointId(seed: ByteArray): String = ed25519PublicKey(seed).toHexString()

    fun guestIds(secret: String): List<String> = (0 until COUNT).map { endpointId(seed(secret, it)) }
}

expect fun ed25519PublicKey(seed: ByteArray): ByteArray
