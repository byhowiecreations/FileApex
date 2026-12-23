@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package com.fileapex.security.crypto

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.convert
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CC_SHA256_CTX
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.CC_SHA256_Final
import platform.CoreCrypto.CC_SHA256_Init
import platform.CoreCrypto.CC_SHA256_Update
import platform.CoreCrypto.kCCHmacAlgSHA256
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

actual fun sha256(data: ByteArray): ByteArray = Sha256Digest().also { it.update(data) }.digest()

actual class Sha256Digest actual constructor() {
    private val context = nativeHeap.alloc<CC_SHA256_CTX>()

    init {
        CC_SHA256_Init(context.ptr)
    }

    actual fun update(bytes: ByteArray, offset: Int, length: Int) {
        require(offset >= 0 && length >= 0 && offset + length <= bytes.size) { "range outside the buffer" }
        if (length == 0) return
        bytes.usePinned { CC_SHA256_Update(context.ptr, it.addressOf(offset), length.convert()) }
    }

    actual fun update(bytes: ByteArray) = update(bytes, 0, bytes.size)

    actual fun digest(): ByteArray {
        val out = ByteArray(CC_SHA256_DIGEST_LENGTH)
        out.asUByteArray().usePinned { CC_SHA256_Final(it.addressOf(0), context.ptr) }
        CC_SHA256_Init(context.ptr)
        return out
    }
}

actual fun secureRandomBytes(size: Int): ByteArray {
    require(size >= 0) { "size must not be negative" }
    val out = ByteArray(size)
    if (size > 0) {
        val status = out.usePinned { SecRandomCopyBytes(kSecRandomDefault, size.convert(), it.addressOf(0)) }
        check(status == errSecSuccess) { "the system random source failed" }
    }
    return out
}

actual fun secureRandomInt(bound: Int): Int {
    require(bound > 0) { "bound must be positive" }
    val limit = (1L shl 32) - ((1L shl 32) % bound)
    while (true) {
        val bytes = secureRandomBytes(4)
        val value = ((bytes[0].toLong() and 0xff) shl 24) or ((bytes[1].toLong() and 0xff) shl 16) or
            ((bytes[2].toLong() and 0xff) shl 8) or (bytes[3].toLong() and 0xff)
        if (value < limit) return (value % bound).toInt()
    }
}

actual fun secureRandomLong(): Long {
    val bytes = secureRandomBytes(8)
    var value = 0L
    for (b in bytes) value = (value shl 8) or (b.toLong() and 0xff)
    return value
}

actual fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    var difference = 0
    for (i in a.indices) difference = difference or (a[i].toInt() xor b[i].toInt())
    return difference == 0
}

actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
    val out = ByteArray(CC_SHA256_DIGEST_LENGTH)
    val emptyKey = ByteArray(1)
    val emptyData = ByteArray(1)
    (if (key.isEmpty()) emptyKey else key).usePinned { keyPin ->
        (if (data.isEmpty()) emptyData else data).usePinned { dataPin ->
            out.usePinned { outPin ->
                CCHmac(kCCHmacAlgSHA256, keyPin.addressOf(0), key.size.convert(), dataPin.addressOf(0), data.size.convert(), outPin.addressOf(0))
            }
        }
    }
    return out
}
