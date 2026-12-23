package com.fileapex.security.tls

import com.fileapex.security.crypto.JcaEcdsaP256Signer
import com.fileapex.membership.DeviceSigningKeys
import com.fileapex.membership.EcEventSigner
import com.fileapex.membership.Ed25519EventSigner
import com.fileapex.membership.EventSigner
import com.fileapex.membership.KeyAlgorithm
import com.fileapex.membership.MembershipKeys
import com.fileapex.membership.StagedRotation
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** The bytes of a stored key: PKCS#8 or an Ed25519 seed for the secret half, SubjectPublicKeyInfo for the public half. */
class EncodedKey(val encoded: ByteArray)

class SigningKeyMaterial(val private: EncodedKey, val public: EncodedKey)

/**
 * The keys this device signs membership records with. It outlives the TLS key: a TLS renewal announces the new pin in a
 * record signed with this key. One sealed file holds the current key, the key it will rotate to (made ahead of time,
 * never kept in memory beyond a call) and, between the two steps of a rotation, the key after that. A key that cannot
 * be read is never replaced silently, and a device that rejoins after a removal gets a new one ([replaceForRejoin]).
 */
class SigningKeyStore(directory: File, vaults: List<TlsSecretVault>) : DeviceSigningKeys {
    private val vaultFile = VaultFile(directory, FILE_NAME, vaults, "SigningKey")
    /** Only the current key stays in memory, as before; the next and staged keys are read from the sealed file when a rotation needs them. */
    private var currentSlot: Slot? = null

    private class Slot(val algorithm: KeyAlgorithm, val secret: ByteArray, val publicKey: ByteArray) {
        val publicBase64: String get() = Base64.getEncoder().encodeToString(publicKey)
    }

    private class Keys(val current: Slot, val next: Slot?, val staged: Slot?)

    @Synchronized
    @Throws(TlsIdentityUnavailableException::class)
    fun getOrCreate(): SigningKeyMaterial {
        val current = current()
        return SigningKeyMaterial(EncodedKey(current.secret), EncodedKey(current.publicKey))
    }

    @Synchronized
    @Throws(TlsIdentityUnavailableException::class)
    fun replaceForRejoin(): SigningKeyMaterial {
        val fresh = generateEc()
        save(Keys(fresh, null, null))
        return SigningKeyMaterial(EncodedKey(fresh.secret), EncodedKey(fresh.publicKey))
    }

    @Synchronized
    override fun signer(deviceId: String): EventSigner = slotSigner(deviceId, current())

    /** The SHA-256 of the key a rotation will switch to; the key is made now when none exists yet. */
    @Synchronized
    @Throws(TlsIdentityUnavailableException::class)
    override fun nextKeyHash(): String = MembershipKeys.pin(ensureNext(load()).next!!.publicBase64)

    /** The first step of a rotation: the key to switch to, and the hash of the key after it. Repeating it changes nothing. */
    @Synchronized
    @Throws(TlsIdentityUnavailableException::class)
    override fun stageRotation(): StagedRotation {
        val keys = ensureNext(load())
        val staged = keys.staged ?: generateEd25519().also { save(Keys(keys.current, keys.next, it)) }
        return StagedRotation(keys.next!!.publicBase64, MembershipKeys.pin(staged.publicBase64))
    }

    /** The last step: the chain holds the new key, so it becomes the current key and the staged one becomes the next. */
    @Synchronized
    @Throws(TlsIdentityUnavailableException::class)
    override fun completeRotation() {
        val keys = load()
        val next = keys.next ?: return
        save(Keys(next, keys.staged, null))
    }

    /** Finishes a rotation that stopped between its two steps: the chain already shows the next key as this device's key. */
    @Synchronized
    @Throws(TlsIdentityUnavailableException::class)
    override fun reconcile(chainKey: String) {
        val keys = load()
        if (keys.next != null && keys.next.publicBase64 == chainKey && keys.current.publicBase64 != chainKey) completeRotation()
    }

    private fun ensureNext(keys: Keys): Keys {
        if (keys.next != null) return keys
        return Keys(keys.current, generateEd25519(), keys.staged).also { save(it) }
    }

    private fun slotSigner(deviceId: String, slot: Slot): EventSigner = when (slot.algorithm) {
        KeyAlgorithm.EC_P256 -> {
            val factory = KeyFactory.getInstance("EC")
            EcEventSigner(deviceId, JcaEcdsaP256Signer(factory.generatePrivate(PKCS8EncodedKeySpec(slot.secret)), factory.generatePublic(X509EncodedKeySpec(slot.publicKey))))
        }
        KeyAlgorithm.ED25519 -> Ed25519EventSigner(deviceId, slot.secret)
    }

    private fun current(): Slot = currentSlot ?: load().current

    private fun load(): Keys = if (vaultFile.exists()) decode(vaultFile.read()) else Keys(generateEc(), null, null).also { save(it) }

    private fun save(keys: Keys) {
        vaultFile.write(encode(keys))
        currentSlot = keys.current
    }

    private fun generateEc(): Slot {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        return Slot(KeyAlgorithm.EC_P256, pair.private.encoded, pair.public.encoded)
    }

    private fun generateEd25519(): Slot {
        val seed = ByteArray(ED25519_SEED_BYTES).also(SecureRandom()::nextBytes)
        val publicSpki = Base64.getDecoder().decode(MembershipKeys.encodeEd25519(com.fileapex.drop.ed25519PublicKey(seed)))
        return Slot(KeyAlgorithm.ED25519, seed, publicSpki)
    }

    private fun encode(keys: Keys): ByteArray {
        val slots = listOfNotNull(keys.current, keys.next, keys.staged)
        val flags = (if (keys.next != null) 1 else 0) or (if (keys.staged != null) 2 else 0)
        val size = MAGIC.size + 1 + slots.sumOf { 1 + 8 + it.secret.size + it.publicKey.size }
        val buffer = ByteBuffer.allocate(size).put(MAGIC).put(flags.toByte())
        for (slot in slots) {
            buffer.put(if (slot.algorithm == KeyAlgorithm.ED25519) ALGORITHM_ED25519 else ALGORITHM_EC)
            buffer.putInt(slot.secret.size).put(slot.secret).putInt(slot.publicKey.size).put(slot.publicKey)
        }
        return buffer.array()
    }

    private fun decode(plain: ByteArray): Keys = try {
        val buffer = ByteBuffer.wrap(plain)
        if (plain.size > MAGIC.size && plain.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            buffer.position(MAGIC.size)
            val flags = buffer.get().toInt()
            val current = readSlot(buffer)
            val next = if (flags and 1 != 0) readSlot(buffer) else null
            val staged = if (flags and 2 != 0) readSlot(buffer) else null
            Keys(current, next, staged)
        } else {
            Keys(readLegacy(buffer), null, null)
        }
    } catch (e: java.security.GeneralSecurityException) {
        throw TlsIdentityUnavailableException("signing key is damaged", e)
    } catch (e: IllegalArgumentException) {
        throw TlsIdentityUnavailableException("signing key is damaged", e)
    } catch (e: java.nio.BufferUnderflowException) {
        throw TlsIdentityUnavailableException("signing key is damaged", e)
    }

    private fun readPart(buffer: ByteBuffer): ByteArray = ByteArray(buffer.getInt().also { require(it in 1..MAX_PART) }).also(buffer::get)

    private fun readSlot(buffer: ByteBuffer): Slot {
        val algorithm = when (buffer.get()) {
            ALGORITHM_EC -> KeyAlgorithm.EC_P256
            ALGORITHM_ED25519 -> KeyAlgorithm.ED25519
            else -> throw IllegalArgumentException("unknown key algorithm")
        }
        return Slot(algorithm, readPart(buffer), readPart(buffer)).also { check(it) }
    }

    /** The first format: one P-256 key pair, private then public. */
    private fun readLegacy(buffer: ByteBuffer): Slot = Slot(KeyAlgorithm.EC_P256, readPart(buffer), readPart(buffer)).also { check(it) }

    private fun check(slot: Slot) {
        require(MembershipKeys.algorithmOf(slot.publicBase64) == slot.algorithm) { "the stored key does not match its algorithm" }
        if (slot.algorithm == KeyAlgorithm.EC_P256) KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(slot.secret))
    }

    private companion object {
        const val FILE_NAME = "signing_key.v1"
        const val MAX_PART = 16 * 1024
        const val ED25519_SEED_BYTES = 32
        const val ALGORITHM_EC: Byte = 1
        const val ALGORITHM_ED25519: Byte = 2
        val MAGIC = "FXK2".toByteArray(Charsets.US_ASCII)
    }
}
