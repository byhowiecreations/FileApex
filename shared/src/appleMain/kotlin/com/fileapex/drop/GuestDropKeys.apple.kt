@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.drop

import com.fileapex.applecrypto.FACrypto
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.crypto.toNSData
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi

actual fun ed25519PublicKey(seed: ByteArray): ByteArray {
    require(seed.size == 32) { "an Ed25519 seed is 32 bytes" }
    return checkNotNull(FACrypto.ed25519PublicKeyWithSeed(seed.toNSData())) { "Ed25519 public key derivation failed" }.toByteArray()
}
