package com.fileapex.security.tls

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.drop.ed25519PublicKey
import com.fileapex.membership.DeviceSigningKeys
import com.fileapex.membership.EcEventSigner
import com.fileapex.membership.Ed25519EventSigner
import com.fileapex.membership.EventSigner
import com.fileapex.membership.KeyAlgorithm
import com.fileapex.membership.MembershipKeys
import com.fileapex.membership.StagedRotation
import com.fileapex.security.AppleKeychain
import com.fileapex.security.crypto.AppleP256Key
import com.fileapex.security.crypto.CryptoException
import com.fileapex.util.Base64Std
import com.fileapex.security.crypto.secureRandomBytes

/**
 * The keys this device signs membership records with, same rules and same blob layout as the JVM SigningKeyStore: the
 * current key, the key a rotation will switch to (made ahead of time) and, between the two steps of a rotation, the key
 * after that. A key that cannot be read is never replaced silently; a device that rejoins after a removal gets a new one.
 */
internal open class AppleSigningKeyStore(private val blob: KeychainBlob) : DeviceSigningKeys {
    private val lock = Lock()
    private var currentSlot: Slot? = null

    private class Slot(val algorithm: KeyAlgorithm, val secret: ByteArray, val publicKey: ByteArray) {
        val publicBase64: String get() = Base64Std.encode(publicKey)
    }

    private class Keys(val current: Slot, val next: Slot?, val staged: Slot?)

    override fun signer(deviceId: String): EventSigner = lock.withLock { slotSigner(deviceId, current()) }

    fun replaceForRejoin() = lock.withLock { save(Keys(generateEc(), null, null)) }

    /** Leaving the cluster: the stored keys and the one held in memory both go. */
    fun erase() = lock.withLock {
        blob.delete()
        currentSlot = null
    }

    override fun nextKeyHash(): String = lock.withLock { MembershipKeys.pin(ensureNext(load()).next!!.publicBase64) }

    override fun stageRotation(): StagedRotation = lock.withLock {
        val keys = ensureNext(load())
        val staged = keys.staged ?: generateEd25519().also { save(Keys(keys.current, keys.next, it)) }
        StagedRotation(keys.next!!.publicBase64, MembershipKeys.pin(staged.publicBase64))
    }

    override fun completeRotation() = lock.withLock {
        val keys = load()
        val next = keys.next ?: return@withLock
        save(Keys(next, keys.staged, null))
    }

    override fun reconcile(chainKey: String) = lock.withLock {
        val keys = load()
        if (keys.next != null && keys.next.publicBase64 == chainKey && keys.current.publicBase64 != chainKey) {
            save(Keys(keys.next, keys.staged, null))
        }
    }

    private fun ensureNext(keys: Keys): Keys {
        if (keys.next != null) return keys
        return Keys(keys.current, generateEd25519(), keys.staged).also { save(it) }
    }

    private fun slotSigner(deviceId: String, slot: Slot): EventSigner = when (slot.algorithm) {
        KeyAlgorithm.EC_P256 -> EcEventSigner(deviceId, AppleP256Key.signer(slot.secret))
        KeyAlgorithm.ED25519 -> Ed25519EventSigner(deviceId, slot.secret)
    }

    private fun current(): Slot = currentSlot ?: load().current

    private fun load(): Keys {
        val stored = blob.read() ?: return Keys(generateEc(), null, null).also { save(it) }
        return try {
            decode(stored)
        } catch (e: IllegalArgumentException) {
            throw TlsIdentityUnavailableException("signing key is damaged", e)
        } catch (e: CryptoException) {
            throw TlsIdentityUnavailableException("signing key is damaged", e)
        }
    }

    private fun save(keys: Keys) {
        blob.write(encode(keys))
        currentSlot = keys.current
    }

    private fun generateEc(): Slot {
        val pkcs8 = AppleP256Key.generate()
        return Slot(KeyAlgorithm.EC_P256, pkcs8, AppleP256Key.signer(pkcs8).spki)
    }

    private fun generateEd25519(): Slot {
        val seed = secureRandomBytes(ED25519_SEED_BYTES)
        val publicSpki = Base64Std.decode(MembershipKeys.encodeEd25519(ed25519PublicKey(seed)))
        return Slot(KeyAlgorithm.ED25519, seed, publicSpki)
    }

    private fun encode(keys: Keys): ByteArray {
        val slots = listOfNotNull(keys.current, keys.next, keys.staged)
        val flags = (if (keys.next != null) 1 else 0) or (if (keys.staged != null) 2 else 0)
        var out = MAGIC + byteArrayOf(flags.toByte())
        for (slot in slots) {
            out += byteArrayOf(if (slot.algorithm == KeyAlgorithm.ED25519) ALGORITHM_ED25519 else ALGORITHM_EC)
            out += int(slot.secret.size) + slot.secret + int(slot.publicKey.size) + slot.publicKey
        }
        return out
    }

    private fun int(value: Int) = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())

    private class Reader(val bytes: ByteArray, var position: Int) {
        fun byte(): Int { require(position < bytes.size) { "truncated" }; return bytes[position++].toInt() }
        fun int(): Int {
            require(position + 4 <= bytes.size) { "truncated" }
            var value = 0
            repeat(4) { value = (value shl 8) or (bytes[position++].toInt() and 0xff) }
            return value
        }
        fun part(): ByteArray {
            val size = int()
            require(size in 1..MAX_PART && position + size <= bytes.size) { "bad part size" }
            return bytes.copyOfRange(position, position + size).also { position += size }
        }
    }

    private fun decode(plain: ByteArray): Keys {
        require(plain.size > MAGIC.size && plain.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "unknown layout" }
        val reader = Reader(plain, MAGIC.size)
        val flags = reader.byte()
        val current = readSlot(reader)
        val next = if (flags and 1 != 0) readSlot(reader) else null
        val staged = if (flags and 2 != 0) readSlot(reader) else null
        require(reader.position == plain.size) { "trailing bytes" }
        return Keys(current, next, staged)
    }

    private fun readSlot(reader: Reader): Slot {
        val algorithm = when (reader.byte().toByte()) {
            ALGORITHM_EC -> KeyAlgorithm.EC_P256
            ALGORITHM_ED25519 -> KeyAlgorithm.ED25519
            else -> throw IllegalArgumentException("unknown key algorithm")
        }
        val slot = Slot(algorithm, reader.part(), reader.part())
        require(MembershipKeys.algorithmOf(slot.publicBase64) == algorithm) { "the stored key does not match its algorithm" }
        if (algorithm == KeyAlgorithm.EC_P256) AppleP256Key.signer(slot.secret)
        return slot
    }

    companion object Default : AppleSigningKeyStore(KeychainItemBlob("com.fileapex.signing", "signing_key.v1")) {
        private const val MAX_PART = 16 * 1024
        private const val ED25519_SEED_BYTES = 32
        private const val ALGORITHM_EC: Byte = 1
        private const val ALGORITHM_ED25519: Byte = 2
        private val MAGIC = "FXK2".encodeToByteArray()
    }
}
