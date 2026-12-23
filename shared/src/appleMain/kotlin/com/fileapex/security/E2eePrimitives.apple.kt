@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security

import com.fileapex.applecrypto.FACrypto
import com.fileapex.security.crypto.CryptoException
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.crypto.toNSData
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi

internal actual object E2eePrimitives {
    actual fun x25519SharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray =
        FACrypto.x25519SharedSecretWithPrivateKey(privateKey.toNSData(), peerPublicKey.toNSData())?.toByteArray()
            ?: throw CryptoException("X25519 agreement failed")

    actual fun x25519PublicKey(privateKey: ByteArray): ByteArray =
        FACrypto.x25519PublicKeyWithPrivateKey(privateKey.toNSData())?.toByteArray() ?: throw CryptoException("invalid X25519 private key")

    actual fun x25519PrivateKey(): ByteArray = FACrypto.x25519PrivateKey()?.toByteArray() ?: throw CryptoException("X25519 key generation failed")

    actual fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 0..255 * 32) { "hkdf output length out of range" }
        return FACrypto.hkdfSha256WithIkm(ikm.toNSData(), salt.toNSData(), info.toNSData(), length)?.toByteArray() ?: throw CryptoException("HKDF failed")
    }
}
