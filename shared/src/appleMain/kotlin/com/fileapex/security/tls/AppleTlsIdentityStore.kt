@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security.tls

import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.platform.currentTimeMillis
import com.fileapex.security.crypto.EcdsaP256Signer
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.crypto.toNSData
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.IOException

/**
 * This device's TLS key and certificate on Apple platforms: a P-256 key in the Keychain, never exported. The pin is the
 * hash of its SPKI like everywhere else. Same lifecycle as the JVM store: a certificate near its end is reissued under
 * the same key, a regenerated key carries a proof signed by the old one, and a device that rejoins after a removal gets
 * a new key with no proof. A key that is stored but cannot be opened is never replaced silently.
 */
internal open class AppleTlsIdentityStore(
    private val label: String,
    private val rotationMarker: KeychainBlob,
    private val clock: () -> Long,
    private val validityDays: Int = VALIDITY_DAYS,
    /** The share sheet process: it uses the key the app made and never creates, renews or replaces one. */
    private var readOnly: Boolean = false
) {
    private val lock = Lock()

    fun getOrCreate(): FATlsIdentity = lock.withLock {
        if (readOnly) return@withLock FATlsIdentity.loadWithLabel(label) ?: throw IOException("the app's TLS identity is not readable here")
        val loaded = FATlsIdentity.loadWithLabel(label) ?: return@withLock FATlsIdentity.createWithLabel(label, validityDays)
            ?: throw IOException("local TLS identity unavailable")
        if (loaded.notAfterEpochMs - clock() >= RENEW_BEFORE_DAYS * DAY_MS) return@withLock loaded
        FATlsIdentity.reissueWithLabel(label, validityDays) ?: throw IOException("local TLS identity could not be renewed")
    }

    /** The share sheet process calls this once at start: from then on the key can be read and nothing else. */
    fun useReadOnly() { readOnly = true }

    fun pin(): String = TlsPinFormat.ofSpki(getOrCreate().spki.toByteArray())

    /** A new key and so a new pin; peers that pinned the old key accept it from the proof the old key signs, kept 90 days. */
    fun regenerate(): FATlsIdentity = lock.withLock {
        val old = FATlsIdentity.loadWithLabel(label)
        var proof: String? = null
        val replaced = FATlsIdentity.replaceWithLabel(label, validityDays) { newSpki ->
            if (old == null) return@replaceWithLabel true
            val issuedAt = clock()
            val oldKey = object : EcdsaP256Signer {
                override val spki: ByteArray = old.spki.toByteArray()
                override fun sign(message: ByteArray): ByteArray = old.sign(message.toNSData())?.toByteArray() ?: throw IOException("the old TLS key could not sign")
            }
            proof = try {
                TlsRotation.encode(TlsRotation.sign(oldKey, TlsPinFormat.ofSpki(newSpki?.toByteArray() ?: return@replaceWithLabel false), issuedAt))
            } catch (e: IOException) {
                println("TlsIdentity: rotation proof not made - ${e::class.simpleName}")
                return@replaceWithLabel false
            }
            true
        } ?: throw IOException("local TLS identity unavailable")
        proof?.let { rotationMarker.write(it.encodeToByteArray()) } ?: rotationMarker.delete()
        replaced
    }

    /**
     * A device the cluster removed comes back as a new join with a new key. No rotation proof is written: nobody should
     * accept it on the old key's word. The old key stays if the new one cannot be stored.
     */
    fun replaceForRejoin(): FATlsIdentity = lock.withLock {
        val replaced = FATlsIdentity.replaceWithLabel(label, validityDays) { true } ?: throw IOException("local TLS identity unavailable")
        rotationMarker.delete()
        replaced
    }

    /** The proof written by the last [regenerate] while it is younger than 90 days and names the current key. */
    fun currentRotationProof(): TlsRotationProof? = lock.withLock {
        val proof = rotationMarker.read()?.decodeToString()?.let(TlsRotation::decode) ?: return@withLock null
        val current = TlsPinFormat.ofSpki(FATlsIdentity.loadWithLabel(label)?.spki?.toByteArray() ?: return@withLock null)
        proof.takeIf { clock() - it.issuedAtEpochMs <= TlsRotation.MAX_AGE_MS && it.newPin.equals(current, ignoreCase = true) }
    }

    fun delete(): Boolean = lock.withLock {
        rotationMarker.delete()
        FATlsIdentity.deleteWithLabel(label)
    }

    companion object Default : AppleTlsIdentityStore("fileapex.tls", KeychainItemBlob("com.fileapex.tls", "tls_rotation.v1"), ::currentTimeMillis) {
        private const val VALIDITY_DAYS = 730
        private const val RENEW_BEFORE_DAYS = 30L
        private const val DAY_MS = 86_400_000L
    }
}
