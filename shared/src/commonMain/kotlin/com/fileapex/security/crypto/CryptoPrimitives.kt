package com.fileapex.security.crypto

/** A cryptographic operation failed: a tag did not verify, or a key or length was unusable. Never carries key material. */
class CryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** SHA-256 of [data]. */
expect fun sha256(data: ByteArray): ByteArray

/** Incremental SHA-256. [digest] returns the hash and resets the state, so the instance can be reused. */
expect class Sha256Digest() {
    fun update(bytes: ByteArray, offset: Int, length: Int)
    fun update(bytes: ByteArray)
    fun digest(): ByteArray
}

/** [size] bytes from the platform's cryptographically secure random source. */
expect fun secureRandomBytes(size: Int): ByteArray

/** A uniformly distributed value in `0 until bound`; [bound] must be positive. */
expect fun secureRandomInt(bound: Int): Int

/** A uniformly distributed 64 bit value. */
expect fun secureRandomLong(): Long

/** True when both arrays have the same length and content; the time taken does not depend on where they differ. */
expect fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean

/** HMAC-SHA256 of [data] under [key]. */
expect fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray
