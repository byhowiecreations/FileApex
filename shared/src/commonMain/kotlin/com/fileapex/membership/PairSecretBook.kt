package com.fileapex.membership

import com.fileapex.concurrent.concurrentSet
import com.fileapex.data.db.PairSecretDao
import com.fileapex.data.db.PairSecretEntity
import com.fileapex.data.db.PairSecretState
import com.fileapex.security.PairLock
import com.fileapex.util.Base64Std
import com.fileapex.util.TimeUtils

/** Which pair secret a message to or from a member uses, and whether a message without one is still taken. */
class PairSecretBook(private val dao: PairSecretDao, private val now: () -> Long = TimeUtils::now) {
    class Key(val secretId: String, val root: ByteArray)

    private val unknown = concurrentSet<String>()

    /** What [peerId] is written to with; null while the pair has not agreed on a secret. */
    suspend fun sending(peerId: String): Key? =
        dao.of(peerId.trim()).firstOrNull { it.retiredAtEpochMs == 0L && it.state != PairSecretState.PENDING.name }?.key()

    /** The secret [secretId] of [peerId], a replaced one for [READ_AFTER_MS] more; an unknown one makes the pair agree again. */
    suspend fun reading(peerId: String, secretId: String): Key {
        val id = peerId.trim()
        val row = dao.of(id).firstOrNull { it.secretId == secretId }
        if (row == null) unknown.add(id)
        checkNotNull(row) { "the pair secret of this message is not known here" }
        check(row.retiredAtEpochMs == 0L || now() - row.retiredAtEpochMs < READ_AFTER_MS) { "the pair secret of this message has expired" }
        return row.key()
    }

    suspend fun seal(plaintext: ByteArray, from: String, to: String, context: String): String? =
        sending(to)?.let { PairLock.seal(it.root, it.secretId, plaintext, from, to, context) }

    suspend fun open(sealed: String, from: String, to: String, context: String): ByteArray {
        val id = PairLock.secretIdOf(sealed).orEmpty()
        require(id.isNotEmpty()) { "damaged message" }
        return PairLock.open(reading(from, id).root, sealed, from, to, context)
    }

    /** True once [peerId] is known to use the secret as well. */
    suspend fun agreed(peerId: String): Boolean = dao.of(peerId.trim()).any { it.confirmedAtEpochMs > 0L }

    /**
     * Throws for a message in an older format from a peer that uses a pair secret. [waiting] is a file key from Drive: it
     * may have been written before the pair agreed, so it is taken for [READ_AFTER_MS] after the first agreement.
     */
    suspend fun requireClassicalAllowed(peerId: String, waiting: Boolean) {
        val since = dao.of(peerId.trim()).filter { it.confirmedAtEpochMs > 0L }.minOfOrNull { it.confirmedAtEpochMs } ?: return
        check(waiting && now() - since < READ_AFTER_MS) { "a message without the pair secret was refused" }
    }

    /** True when one of [sealed], each written for the device it is listed under, still has the older lock although that pair has a secret by now. */
    suspend fun hasOlderLock(sealed: Map<String, String>): Boolean =
        sealed.any { (peerId, text) -> PairLock.secretIdOf(text) == null && sending(peerId) != null }

    internal fun sawUnknown(peerId: String): Boolean = unknown.contains(peerId)

    internal fun clearUnknown(peerId: String) {
        unknown.remove(peerId)
    }

    /** A row whose root cannot be opened right now is an error, never a reason to fall back to the older lock. */
    private fun PairSecretEntity.key(): Key {
        check(root.isNotEmpty()) { "the pair secret cannot be opened right now" }
        return Key(secretId, Base64Std.decode(root))
    }

    companion object {
        /** As long as a relayed file waits in Drive. */
        const val READ_AFTER_MS = 72L * 60L * 60L * 1000L
    }
}
