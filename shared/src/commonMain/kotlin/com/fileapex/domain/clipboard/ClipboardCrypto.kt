package com.fileapex.domain.clipboard

import com.fileapex.security.E2eePrimitives
import com.fileapex.security.E2eePrimitives.hkdfSha256
import com.fileapex.security.E2eePrimitives.x25519SharedSecret
import com.fileapex.security.crypto.AesGcm
import com.fileapex.security.crypto.hmacSha256
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.security.wipe
import com.fileapex.util.Base64Std

object ClipboardCrypto {
    private const val HKDF_INFO = "FileApex-Clipboard-v1"
    private const val HELLO_HKDF_INFO = "FileApex-Hello-v1"

    data class KeyPairMaterial(
        val privateKey: ByteArray,
        val publicKey: ByteArray
    ) {
        fun publicKeyBase64(): String = Base64Std.encode(publicKey)
    }

    fun generateKeyPair(): KeyPairMaterial {
        val privateKey = E2eePrimitives.x25519PrivateKey()
        return KeyPairMaterial(privateKey = privateKey, publicKey = E2eePrimitives.x25519PublicKey(privateKey))
    }

    fun decodeKey(base64: String, label: String): ByteArray {
        val raw = Base64Std.decode(base64.trim())
        require(raw.size == 32) { "Invalid clipboard $label length" }
        return raw
    }

    fun publicKeyFromPrivate(privateKey: ByteArray): ByteArray = E2eePrimitives.x25519PublicKey(privateKey)

    fun encrypt(
        plaintext: ByteArray,
        localPrivateKey: ByteArray,
        peerPublicKey: ByteArray,
        salt: String,
        aad: ByteArray? = null
    ): String {
        val key = deriveAesKey(localPrivateKey, peerPublicKey, salt)
        val iv = secureRandomBytes(AesGcm.NONCE_BYTES)
        val encrypted = try {
            AesGcm.seal(key, iv, aad ?: ByteArray(0), plaintext)
        } finally {
            key.wipe()
        }
        return Base64Std.encode(iv + encrypted)
    }

    fun decrypt(
        payloadBase64: String,
        localPrivateKey: ByteArray,
        peerPublicKey: ByteArray,
        salt: String,
        aad: ByteArray? = null
    ): ByteArray {
        val payload = Base64Std.decode(payloadBase64.trim())
        require(payload.size > AesGcm.NONCE_BYTES) { "Encrypted clipboard payload too short" }
        val key = deriveAesKey(localPrivateKey, peerPublicKey, salt)
        try {
            return AesGcm.open(key, payload.copyOfRange(0, AesGcm.NONCE_BYTES), aad ?: ByteArray(0), payload, AesGcm.NONCE_BYTES, payload.size - AesGcm.NONCE_BYTES)
        } finally {
            key.wipe()
        }
    }

    /** HMAC-SHA256 of [data] under a key derived for wake hellos only, never the clipboard encryption key. */
    fun authenticate(data: ByteArray, localPrivateKey: ByteArray, peerPublicKey: ByteArray, salt: String): ByteArray {
        val shared = x25519SharedSecret(localPrivateKey, peerPublicKey)
        try {
            val key = hkdfSha256(shared, salt.encodeToByteArray(), HELLO_HKDF_INFO.encodeToByteArray(), 32)
            try {
                return hmacSha256(key, data)
            } finally {
                key.wipe()
            }
        } finally {
            shared.wipe()
        }
    }

    fun pairSalt(deviceIdA: String, deviceIdB: String): String {
        return listOf(deviceIdA.trim(), deviceIdB.trim()).sorted().joinToString("|")
    }

    private fun deriveAesKey(
        localPrivateKey: ByteArray,
        peerPublicKey: ByteArray,
        salt: String
    ): ByteArray {
        val shared = x25519SharedSecret(localPrivateKey, peerPublicKey)
        try {
            return hkdfSha256(
                ikm = shared,
                salt = salt.encodeToByteArray(),
                info = HKDF_INFO.encodeToByteArray(),
                length = 32
            )
        } finally {
            shared.wipe()
        }
    }
}
