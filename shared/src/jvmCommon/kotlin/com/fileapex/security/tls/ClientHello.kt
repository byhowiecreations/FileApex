package com.fileapex.security.tls

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream

/** Reads which key exchanges a TLS client offers from its first record, before anything is answered. */
internal object ClientHello {
    private const val RECORD_HEADER = 5
    private const val HANDSHAKE_RECORD = 22
    private const val CLIENT_HELLO = 1
    private const val MAX_RECORD = 16 * 1024
    private const val SUPPORTED_GROUPS = 10
    private const val VERSION_AND_RANDOM = 2 + 32

    /** X25519MLKEM768, SecP384r1MLKEM1024 and SecP256r1MLKEM768. */
    private val hybrids = setOf(0x11ec, 0x11ed, 0x11eb)

    /** The first TLS record with its header. */
    fun read(input: InputStream): ByteArray {
        val header = ByteArray(RECORD_HEADER)
        val data = DataInputStream(input)
        data.readFully(header)
        val length = u16(header, 3)
        if (header[0].toInt() != HANDSHAKE_RECORD || length == 0 || length > MAX_RECORD) throw IOException("not a TLS handshake")
        val record = header.copyOf(RECORD_HEADER + length)
        data.readFully(record, RECORD_HEADER, length)
        return record
    }

    /** True only for a complete hello that names its groups and has no hybrid among them; anything unreadable counts as able to do more. */
    fun offersClassicalOnly(record: ByteArray): Boolean = try {
        groups(record)?.let { offered -> offered.isNotEmpty() && offered.none { it in hybrids } } ?: false
    } catch (_: IndexOutOfBoundsException) {
        false
    }

    private fun groups(record: ByteArray): List<Int>? {
        var at = RECORD_HEADER
        if (record[at].toInt() != CLIENT_HELLO) return null
        at += 4 + VERSION_AND_RANDOM
        at += 1 + u8(record, at)
        at += 2 + u16(record, at)
        at += 1 + u8(record, at)
        val end = at + 2 + u16(record, at)
        at += 2
        while (at < end) {
            val type = u16(record, at)
            val length = u16(record, at + 2)
            if (type == SUPPORTED_GROUPS) return List(u16(record, at + 4) / 2) { u16(record, at + 6 + 2 * it) }
            at += 4 + length
        }
        return null
    }

    private fun u8(bytes: ByteArray, at: Int) = bytes[at].toInt() and 255
    private fun u16(bytes: ByteArray, at: Int) = (u8(bytes, at) shl 8) or u8(bytes, at + 1)
}
