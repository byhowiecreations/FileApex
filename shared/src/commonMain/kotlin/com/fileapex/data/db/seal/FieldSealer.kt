package com.fileapex.data.db.seal

import com.fileapex.util.Base64Std
import com.fileapex.security.crypto.AesGcm
import com.fileapex.security.crypto.CryptoException
import com.fileapex.security.crypto.secureRandomBytes

/**
 * Seals one text column value as `fe1:` + base64(nonce + AES-256-GCM ciphertext and tag). The associated data is
 * `table.column`, so a sealed value is useless in another column. Empty text stays empty. A value without the prefix is
 * legacy plain text and is returned as is.
 */
class FieldSealer(key: ByteArray) {
    init { require(key.size == KEY_BYTES) { "field key must be 32 bytes" } }

    /** Its own copy: callers erase the array they pass in. */
    private val key = key.copyOf()

    fun isSealed(stored: String): Boolean = stored.startsWith(PREFIX)

    fun seal(table: String, column: String, plain: String): String {
        if (plain.isEmpty()) return plain
        val nonce = secureRandomBytes(AesGcm.NONCE_BYTES)
        return PREFIX + Base64Std.encode(nonce + AesGcm.seal(key, nonce, aad(table, column), plain.encodeToByteArray()))
    }

    /** The plain text, or null when a sealed value cannot be opened (wrong key, altered, moved to another column). */
    fun open(table: String, column: String, stored: String): String? {
        if (!isSealed(stored)) return stored
        return try {
            val raw = Base64Std.decode(stored.substring(PREFIX.length))
            if (raw.size <= AesGcm.NONCE_BYTES + AesGcm.TAG_BYTES) return null
            AesGcm.open(key, raw.copyOfRange(0, AesGcm.NONCE_BYTES), aad(table, column), raw, AesGcm.NONCE_BYTES, raw.size - AesGcm.NONCE_BYTES).decodeToString()
        } catch (_: CryptoException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun aad(table: String, column: String) = "$table.$column".encodeToByteArray()

    companion object {
        const val PREFIX = "fe1:"
        const val KEY_BYTES = AesGcm.KEY_BYTES
    }
}
