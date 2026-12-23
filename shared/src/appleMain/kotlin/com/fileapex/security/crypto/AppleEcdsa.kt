@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security.crypto

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFTypeRef
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Security.SecKeyCreateWithData
import platform.Security.SecKeyRef
import platform.Security.SecKeyVerifySignature
import platform.Security.kSecAttrKeyClass
import platform.Security.kSecAttrKeyClassPublic
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeECSECPrimeRandom
import platform.Security.kSecKeyAlgorithmECDSASignatureMessageX962SHA256

/** DER SubjectPublicKeyInfo of a P-256 key: this fixed 26 byte header, then the 65 byte uncompressed point. */
private val P256_SPKI_HEADER = byteArrayOf(
    0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x02, 0x01,
    0x06, 0x08, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00
)

private fun p256Point(spki: ByteArray): ByteArray? {
    if (spki.size != P256_SPKI_HEADER.size + 65) return null
    for (i in P256_SPKI_HEADER.indices) if (spki[i] != P256_SPKI_HEADER[i]) return null
    if (spki[P256_SPKI_HEADER.size] != 4.toByte()) return null
    return spki.copyOfRange(P256_SPKI_HEADER.size, spki.size)
}

/** A retained copy of a CoreFoundation constant as a Foundation object, so it can key a Kotlin map. */
private fun cfObject(constant: CFTypeRef?): Any? = CFBridgingRelease(CFRetain(constant))

private fun publicKeyOrNull(spki: ByteArray): SecKeyRef? {
    val point = p256Point(spki) ?: return null
    val attributes = CFBridgingRetain(
        mapOf(
            cfObject(kSecAttrKeyType) to cfObject(kSecAttrKeyTypeECSECPrimeRandom),
            cfObject(kSecAttrKeyClass) to cfObject(kSecAttrKeyClassPublic)
        )
    ) as CFDictionaryRef?
    val data = CFBridgingRetain(point.toNSData())
    try {
        return SecKeyCreateWithData(data as CFDataRef?, attributes, null)
    } finally {
        CFRelease(data)
        CFRelease(attributes)
    }
}

internal actual fun platformEcdsaVerify(spki: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
    val key = publicKeyOrNull(spki) ?: return false
    val messageData = CFBridgingRetain(message.toNSData())
    val signatureData = CFBridgingRetain(signature.toNSData())
    try {
        return SecKeyVerifySignature(key, kSecKeyAlgorithmECDSASignatureMessageX962SHA256, messageData as CFDataRef?, signatureData as CFDataRef?, null)
    } finally {
        CFRelease(messageData)
        CFRelease(signatureData)
        CFRelease(key)
    }
}

internal actual fun platformIsP256Spki(spki: ByteArray): Boolean {
    val key = publicKeyOrNull(spki) ?: return false
    CFRelease(key)
    return true
}
