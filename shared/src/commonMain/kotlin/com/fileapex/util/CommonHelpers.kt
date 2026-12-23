package com.fileapex.util

import com.fileapex.security.crypto.secureRandomBytes
import kotlin.time.TimeSource

/** As `Map.merge` of the JDK: stores [value] when [key] is absent, else the result of [remap], removing the key when that is null. */
fun <K, V : Any> MutableMap<K, V>.merge(key: K, value: V, remap: (V, V) -> V?): V? {
    val old = get(key)
    val next = if (old == null) value else remap(old, value)
    if (next == null) remove(key) else put(key, next)
    return next
}

private val monotonicOrigin = TimeSource.Monotonic.markNow()

/** Nanoseconds on a clock that only moves forward, for measuring elapsed time. The zero point is not meaningful. */
fun monotonicNanos(): Long = monotonicOrigin.elapsedNow().inWholeNanoseconds

/** A random (version 4) UUID in its lowercase 8-4-4-4-12 text form. */
fun randomUuidString(): String {
    val bytes = secureRandomBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
    val hex = bytes.toHexString()
    return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
}

/** [a] + [b], or null when the sum does not fit in a Long. */
fun addExactOrNull(a: Long, b: Long): Long? {
    val sum = a + b
    return if (((a xor sum) and (b xor sum)) < 0) null else sum
}

/** The four bytes of this Int, most significant first. */
fun Int.toBigEndianBytes(): ByteArray = ByteArray(4) { (this ushr (24 - 8 * it)).toByte() }

/** The eight bytes of this Long, most significant first. */
fun Long.toBigEndianBytes(): ByteArray = ByteArray(8) { (this ushr (56 - 8 * it)).toByte() }

fun ByteArray.readBigEndianInt(offset: Int): Int {
    var value = 0
    for (i in 0 until 4) value = (value shl 8) or (this[offset + i].toInt() and 0xff)
    return value
}

fun ByteArray.readBigEndianLong(offset: Int): Long {
    var value = 0L
    for (i in 0 until 8) value = (value shl 8) or (this[offset + i].toLong() and 0xff)
    return value
}
