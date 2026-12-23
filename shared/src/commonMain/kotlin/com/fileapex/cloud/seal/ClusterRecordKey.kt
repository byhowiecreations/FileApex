package com.fileapex.cloud.seal

import com.fileapex.util.Base64Std
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.data.db.seal.FieldSealer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.fileapex.util.cancellableCatching

/**
 * The key that seals the personal fields of this user's cloud device records (name, address, port). Every device of
 * the cluster holds the same one and hands it to its paired peers over the pinned, end-to-end encrypted pin exchange.
 * The higher [epoch] wins (a rotation raises it); for equal epochs the lower [id] wins, so devices that each made a
 * key before they met all settle on the same one. [chainSeq] is the membership chain's seq when the key was made for a
 * removal (0 before that): a device passes the key on only once its own chain has reached it (see [ClusterKeyHandover]).
 * A [postQuantum] key was only ever sent under pair secrets and beats every key that was not, whatever its epoch.
 */
@Serializable
class ClusterRecordKey(val epoch: Int, val id: String, private val keyBase64: String, val chainSeq: Long = 0L, val postQuantum: Boolean = false) {
    fun withChainSeq(seq: Long): ClusterRecordKey = ClusterRecordKey(epoch, id, keyBase64, seq, postQuantum)

    fun bytes(): ByteArray = Base64Std.decode(keyBase64)

    fun sealer(): FieldSealer {
        val raw = bytes()
        return try { FieldSealer(raw) } finally { raw.fill(0) }
    }

    fun beats(other: ClusterRecordKey?): Boolean = when {
        other == null -> true
        postQuantum != other.postQuantum -> postQuantum
        else -> epoch > other.epoch || (epoch == other.epoch && id < other.id)
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    fun isWellFormed(): Boolean = id.isNotBlank() && cancellableCatching("decoding the cluster record key") { bytes().size == KEY_BYTES }.getOrDefault(false)

    companion object {
        const val KEY_BYTES = 32
        private val json = Json { ignoreUnknownKeys = true }

        fun generate(epoch: Int = 1, postQuantum: Boolean = false): ClusterRecordKey {
            val key = secureRandomBytes(KEY_BYTES)
            val id = secureRandomBytes(8).toHexString()
            return ClusterRecordKey(epoch, id, Base64Std.encode(key), postQuantum = postQuantum).also { key.fill(0) }
        }

        /** Null for a damaged key, and for the blank value that stands for no key yet. */
        fun fromJson(text: String): ClusterRecordKey? {
            if (text.isBlank()) return null
            return cancellableCatching("ClusterRecordKey: json.decodeFromString") { json.decodeFromString(serializer(), text) }.getOrNull()?.takeIf { it.isWellFormed() }
        }
    }
}
