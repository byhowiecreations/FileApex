@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security.crypto

import com.fileapex.applecrypto.FACrypto
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

internal fun ByteArray.toNSData(offset: Int = 0, length: Int = size - offset): NSData {
    if (length == 0) return NSData()
    return usePinned { NSData.create(bytes = it.addressOf(offset), length = length.toULong()) }
}

internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    return ByteArray(size).also { out -> out.usePinned { memcpy(it.addressOf(0), bytes, length) } }
}

internal actual fun platformAesGcmSeal(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int, length: Int): ByteArray =
    FACrypto.aesGcmSealWithKey(key.toNSData(), nonce.toNSData(), aad.toNSData(), data.toNSData(offset, length))?.toByteArray()
        ?: throw CryptoException("AES-GCM seal failed")

internal actual fun platformAesGcmOpen(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int, length: Int): ByteArray =
    FACrypto.aesGcmOpenWithKey(key.toNSData(), nonce.toNSData(), aad.toNSData(), data.toNSData(offset, length))?.toByteArray()
        ?: throw CryptoException("AES-GCM tag did not verify")
