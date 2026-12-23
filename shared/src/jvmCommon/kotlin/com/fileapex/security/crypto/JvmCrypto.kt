package com.fileapex.security.crypto

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val random = SecureRandom()

actual fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

actual class Sha256Digest actual constructor() {
    private val digest = MessageDigest.getInstance("SHA-256")
    actual fun update(bytes: ByteArray, offset: Int, length: Int) = digest.update(bytes, offset, length)
    actual fun update(bytes: ByteArray) = digest.update(bytes)
    actual fun digest(): ByteArray = digest.digest()
}

actual fun secureRandomBytes(size: Int): ByteArray {
    require(size >= 0) { "size must not be negative" }
    return ByteArray(size).also(random::nextBytes)
}

actual fun secureRandomInt(bound: Int): Int {
    require(bound > 0) { "bound must be positive" }
    return random.nextInt(bound)
}

actual fun secureRandomLong(): Long = random.nextLong()

actual fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data)
}

internal actual fun platformAesGcmSeal(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int, length: Int): ByteArray = try {
    gcm(Cipher.ENCRYPT_MODE, key, nonce, aad).doFinal(data, offset, length)
} catch (e: GeneralSecurityException) {
    throw CryptoException("AES-GCM seal failed", e)
}

internal actual fun platformAesGcmOpen(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int, length: Int): ByteArray = try {
    gcm(Cipher.DECRYPT_MODE, key, nonce, aad).doFinal(data, offset, length)
} catch (e: GeneralSecurityException) {
    throw CryptoException("AES-GCM tag did not verify", e)
}

private fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray): Cipher =
    Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(AesGcm.TAG_BYTES * 8, nonce))
        updateAAD(aad)
    }

private fun publicKeyOrNull(spki: ByteArray): PublicKey? = try {
    KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
} catch (_: GeneralSecurityException) {
    null
}

internal actual fun platformEcdsaVerify(spki: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
    val key = publicKeyOrNull(spki) ?: return false
    return try {
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(message)
            verify(signature)
        }
    } catch (_: GeneralSecurityException) {
        false
    }
}

internal actual fun platformIsP256Spki(spki: ByteArray): Boolean =
    (publicKeyOrNull(spki) as? ECPublicKey)?.params?.order?.bitLength() == 256

/** The JCA signer for a key pair held as Java keys (the Android and desktop key stores). */
class JcaEcdsaP256Signer(private val privateKey: PrivateKey, publicKey: PublicKey) : EcdsaP256Signer {
    override val spki: ByteArray = publicKey.encoded

    override fun sign(message: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").run {
            initSign(privateKey)
            update(message)
            sign()
        }
}
