@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security.crypto

import com.fileapex.applecrypto.FACrypto
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi

/** P-256 signing keys held as PKCS#8 bytes, the encoding the JVM stores, so a key blob means the same on every platform. */
internal object AppleP256Key {
    fun generate(): ByteArray = FACrypto.p256GeneratePkcs8()?.toByteArray() ?: throw CryptoException("P-256 key generation failed")

    fun signer(pkcs8: ByteArray): EcdsaP256Signer {
        val spki = FACrypto.p256PublicSpkiWithPkcs8(pkcs8.toNSData())?.toByteArray() ?: throw CryptoException("not a P-256 private key")
        return object : EcdsaP256Signer {
            override val spki: ByteArray = spki
            override fun sign(message: ByteArray): ByteArray =
                FACrypto.p256SignWithPkcs8(pkcs8.toNSData(), message.toNSData())?.toByteArray() ?: throw CryptoException("ECDSA sign failed")
        }
    }
}
