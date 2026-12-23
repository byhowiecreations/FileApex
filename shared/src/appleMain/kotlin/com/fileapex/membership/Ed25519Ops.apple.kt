@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.membership

import com.fileapex.applecrypto.FACrypto
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.crypto.toNSData
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi

actual fun ed25519Sign(seed: ByteArray, message: ByteArray): ByteArray {
    require(seed.size == 32) { "an Ed25519 seed is 32 bytes" }
    return checkNotNull(FACrypto.ed25519SignWithSeed(seed.toNSData(), message.toNSData())) { "Ed25519 signing failed" }.toByteArray()
}

actual fun ed25519Verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
    if (publicKey.size != 32 || signature.size != 64) return false
    return FACrypto.ed25519VerifyWithPublicKey(publicKey.toNSData(), message.toNSData(), signature.toNSData())
}
