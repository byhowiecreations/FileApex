package com.fileapex.membership

import com.fileapex.data.db.PairSecretDao
import com.fileapex.data.db.PairSecretEntity
import com.fileapex.data.db.PairSecretState
import com.fileapex.domain.clipboard.ClipboardCrypto
import com.fileapex.security.PairLock
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.security.useAndWipe
import com.fileapex.util.Base64Std
import com.fileapex.util.TimeUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** The sender's newest secret of this pair with a proof that it holds it. [secret] is set only while the lower id offers a new one. */
@Serializable
data class PairSecretMessage(
    val id: String = "",
    val state: String = "",
    val proof: String = "",
    val secret: String = "",
    /** The sender has no secret, or one that no longer fits, and wants a new one. */
    val renew: Boolean = false
)

/**
 * How two members agree on a pair secret, over pinned post-quantum TLS only. The device with the lower id makes it, so
 * there are never two competing ones. Each message says what its sender holds and proves it, so a lost reply, a restart
 * or both sides starting at once ends in the same place. A secret is stored before it is mentioned: whatever one side
 * seals with, the other can already read. The proof covers both X25519 keys, so two devices that disagree about a key never start using a secret.
 */
class PairSecretAgreement(
    private val selfId: String,
    private val dao: PairSecretDao,
    private val book: PairSecretBook,
    private val ownKeys: () -> ClipboardCrypto.KeyPairMaterial,
    /** The X25519 key on record for a member; blank when there is none. */
    private val peerKey: suspend (String) -> String,
    private val now: () -> Long = TimeUtils::now
) {
    private class Keys(val own: ClipboardCrypto.KeyPairMaterial, val peerPublic: ByteArray, val tag: String)

    private val mutex = Mutex()

    /** True while both devices use a secret made with their present keys. */
    suspend fun settled(peerId: String): Boolean {
        val tag = keysWith(peerId)?.tag ?: return false
        val newest = newest(peerId) ?: return false
        return newest.state == PairSecretState.CONFIRMED.name && newest.keysTag == tag && !book.sawUnknown(peerId)
    }

    suspend fun purgeExpired() = dao.deleteRetiredBefore(now() - PairSecretBook.READ_AFTER_MS)

    /** Runs the exchange with [peerId]; [post] sends a message and returns the answer, null when none came. True when both use the secret. */
    suspend fun agree(peerId: String, post: suspend (PairSecretMessage) -> PairSecretMessage?): Boolean {
        var out = opening(peerId) ?: return false
        repeat(MAX_ROUNDS) {
            val reply = post(out) ?: return false
            out = handle(peerId, reply) ?: return false
            if (reply.state == PairSecretState.CONFIRMED.name && settled(peerId)) return true
        }
        return false
    }

    /**
     * What this device says first; null when the peer has no key here or is no member. It never carries a secret: one is
     * made only for a peer that answered, which it does only where its TLS is post-quantum as well.
     */
    internal suspend fun opening(peerId: String): PairSecretMessage? = mutex.withLock {
        val keys = keysWith(peerId) ?: return@withLock null
        if (makesSecret(peerId)) PairSecretMessage(renew = true) else ask(peerId, keys, unproven = false)
    }

    /** Applies what [peerId] said and returns the answer; null when it is refused. */
    suspend fun handle(peerId: String, message: PairSecretMessage): PairSecretMessage? = mutex.withLock {
        val keys = keysWith(peerId) ?: return@withLock null
        if (message.secret.isNotEmpty() && (makesSecret(peerId) || !take(peerId, keys, message))) return@withLock null
        val shown = dao.of(peerId).firstOrNull {
            it.secretId == message.id && it.retiredAtEpochMs == 0L && it.root.isNotEmpty() &&
                PairLock.proves(Base64Std.decode(it.root), message.id, message.state, from = peerId, to = selfId, proof = message.proof)
        }
        if (shown != null && message.state != PairSecretState.PENDING.name && shown.state != PairSecretState.CONFIRMED.name) {
            dao.confirm(peerId, shown.secretId, now())
            book.clearUnknown(peerId)
        }
        if (!makesSecret(peerId)) return@withLock ask(peerId, keys, unproven = message.id.isNotEmpty() && shown == null)
        val mine = newest(peerId)
        val agrees = shown != null && mine?.secretId == shown.secretId && mine.keysTag == keys.tag
        if (agrees && !message.renew && !book.sawUnknown(peerId)) status(mine) else offer(peerId, keys)
    }

    private fun makesSecret(peerId: String) = selfId < peerId

    private suspend fun newest(peerId: String) = dao.of(peerId).firstOrNull { it.retiredAtEpochMs == 0L }

    private suspend fun keysWith(peerId: String): Keys? {
        val theirs = peerKey(peerId).trim().ifEmpty { return null }
        val own = ownKeys()
        return Keys(own, ClipboardCrypto.decodeKey(theirs, "public key"), PairLock.keysTag(own.publicKeyBase64(), theirs))
    }

    /** The offer still open for the present keys, else a new one. */
    private suspend fun offer(peerId: String, keys: Keys): PairSecretMessage? {
        val open = newest(peerId)?.takeIf { it.state == PairSecretState.PENDING.name && it.keysTag == keys.tag && it.offer.isNotEmpty() }
        if (open != null) return status(open)
        val made = secureRandomBytes(PairLock.SECRET_BYTES).useAndWipe { row(peerId, keys, PairLock.newId(), it, PairSecretState.PENDING, offer = Base64Std.encode(it)) }
        return if (dao.add(made, now())) status(made) else null
    }

    /** The device with the higher id never offers: it says what it holds and asks for a new secret when that does not fit. */
    private suspend fun ask(peerId: String, keys: Keys, unproven: Boolean): PairSecretMessage {
        val mine = newest(peerId) ?: return PairSecretMessage(renew = true)
        return status(mine).copy(renew = unproven || mine.keysTag != keys.tag || book.sawUnknown(peerId))
    }

    private suspend fun take(peerId: String, keys: Keys, message: PairSecretMessage): Boolean {
        if (!PairLock.isId(message.id) || message.secret.length > MAX_SECRET_CHARS) return false
        if (dao.of(peerId).any { it.secretId == message.id }) return true
        val secret = try {
            Base64Std.decode(message.secret)
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (secret.size != PairLock.SECRET_BYTES) return false
        val row = secret.useAndWipe { row(peerId, keys, message.id, it, PairSecretState.ACTIVE, offer = "") }
        if (!PairLock.proves(Base64Std.decode(row.root), message.id, message.state, from = peerId, to = selfId, proof = message.proof)) return false
        return dao.add(row, now()).also { if (it) book.clearUnknown(peerId) }
    }

    private suspend fun row(peerId: String, keys: Keys, id: String, secret: ByteArray, state: PairSecretState, offer: String): PairSecretEntity {
        val root = PairLock.root(keys.own.privateKey, keys.peerPublic, selfId, peerId, secret).useAndWipe { Base64Std.encode(it) }
        // Always after the ones before it, also when the clock was set back.
        val at = maxOf(now(), (dao.of(peerId).firstOrNull()?.createdAtEpochMs ?: 0L) + 1)
        return PairSecretEntity(peerId, id, root, offer, keys.tag, state.name, at)
    }

    private fun status(row: PairSecretEntity): PairSecretMessage {
        check(row.root.isNotEmpty()) { "the pair secret cannot be opened right now" }
        val peerId = row.deviceId
        return PairSecretMessage(row.secretId, row.state, PairLock.proof(Base64Std.decode(row.root), row.secretId, row.state, from = selfId, to = peerId), row.offer)
    }

    private companion object {
        const val MAX_ROUNDS = 5
        const val MAX_SECRET_CHARS = 64
    }
}
