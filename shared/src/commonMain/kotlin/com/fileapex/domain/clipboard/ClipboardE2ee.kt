package com.fileapex.domain.clipboard

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.settings.BaseAppSettings
import com.fileapex.data.settings.SecretAvailability
import com.fileapex.di.FileApexServices
import com.fileapex.security.PairLock
import com.fileapex.util.Base64Std

object ClipboardE2ee {
    fun publicKeyBase64(): String = ClipboardIdentityStore.ensureKeyPair().publicKeyBase64()

    internal fun keyPair(): ClipboardCrypto.KeyPairMaterial = ClipboardIdentityStore.ensureKeyPair()

    /** Replaces this device's key with a new one under the same device id and returns the new public key. */
    fun rotateKey(deviceId: String): String = ClipboardIdentityStore.rotate(deviceId)

    /**
     * Seals [plaintext] for a member: under the pair secret once the pair has one, else in the older format. [context] is
     * bound into the ciphertext where the format allows it (the clipboard push passes its timestamp).
     */
    suspend fun encrypt(
        plaintext: ByteArray,
        localDeviceId: String,
        peerDeviceId: String,
        peerPublicKeyBase64: String,
        context: String = ""
    ): String = FileApexServices.pairSecrets?.seal(plaintext, localDeviceId, peerDeviceId, context)
        ?: encryptClassical(plaintext, localDeviceId, peerDeviceId, peerPublicKeyBase64, context)

    /** Opens what a member sealed. The older format is refused from a member that uses a pair secret; [waiting] is a file key from Drive, see [com.fileapex.membership.PairSecretBook.requireClassicalAllowed]. */
    suspend fun decrypt(
        ciphertextBase64: String,
        localDeviceId: String,
        peerDeviceId: String,
        peerPublicKeyBase64: String,
        context: String = "",
        waiting: Boolean = false
    ): ByteArray {
        val secrets = FileApexServices.pairSecrets
        if (PairLock.secretIdOf(ciphertextBase64) != null) {
            return checkNotNull(secrets) { "the pair secrets are not open yet" }.open(ciphertextBase64, peerDeviceId, localDeviceId, context)
        }
        secrets?.requireClassicalAllowed(peerDeviceId, waiting)
        return decryptClassical(ciphertextBase64, localDeviceId, peerDeviceId, peerPublicKeyBase64, context)
    }

    /** The lock from the two X25519 keys alone. For everything but [encrypt] only for what the pin announcement carries: it must work before a pair has a secret. */
    internal fun encryptClassical(
        plaintext: ByteArray,
        localDeviceId: String,
        peerDeviceId: String,
        peerPublicKeyBase64: String,
        context: String = ""
    ): String {
        val keys = ClipboardIdentityStore.ensureKeyPair()
        val bound = PeerE2eeVersions.supportsBoundFormat(peerDeviceId)
        val sealed = ClipboardCrypto.encrypt(
            plaintext = plaintext,
            localPrivateKey = keys.privateKey,
            peerPublicKey = ClipboardCrypto.decodeKey(peerPublicKeyBase64, "public key"),
            salt = ClipboardCrypto.pairSalt(localDeviceId, peerDeviceId),
            aad = if (bound) boundData(localDeviceId, peerDeviceId, context) else null
        )
        return if (bound) BOUND_PREFIX + sealed else sealed
    }

    internal fun decryptClassical(
        ciphertextBase64: String,
        localDeviceId: String,
        peerDeviceId: String,
        peerPublicKeyBase64: String,
        context: String = ""
    ): ByteArray {
        val keys = ClipboardIdentityStore.ensureKeyPair()
        val bound = ciphertextBase64.startsWith(BOUND_PREFIX)
        return ClipboardCrypto.decrypt(
            payloadBase64 = ciphertextBase64.removePrefix(BOUND_PREFIX),
            localPrivateKey = keys.privateKey,
            peerPublicKey = ClipboardCrypto.decodeKey(peerPublicKeyBase64, "public key"),
            salt = ClipboardCrypto.pairSalt(localDeviceId, peerDeviceId),
            aad = if (bound) boundData(peerDeviceId, localDeviceId, context) else null
        )
    }

    /** The format of a sealed message for the log: `v3` is the pair secret. */
    internal fun formatOf(sealed: String): String = when {
        PairLock.secretIdOf(sealed) != null -> "v3"
        sealed.startsWith(BOUND_PREFIX) -> "v2"
        else -> "v1"
    }

    /** Sender, recipient and context are authenticated with the ciphertext, so a message cannot be reflected back or replayed under another timestamp. */
    private fun boundData(from: String, to: String, context: String): ByteArray =
        "FileApex-E2EE-v2|${from.trim()}|${to.trim()}|$context".encodeToByteArray()

    private const val BOUND_PREFIX = "v2."

    fun authenticate(
        data: ByteArray,
        localDeviceId: String,
        peerDeviceId: String,
        peerPublicKeyBase64: String
    ): ByteArray {
        val keys = ClipboardIdentityStore.ensureKeyPair()
        return ClipboardCrypto.authenticate(
            data = data,
            localPrivateKey = keys.privateKey,
            peerPublicKey = ClipboardCrypto.decodeKey(peerPublicKeyBase64, "public key"),
            salt = ClipboardCrypto.pairSalt(localDeviceId, peerDeviceId)
        )
    }
}

internal object ClipboardIdentityStore {
    private val lock = Lock()
    private var cached: Pair<String, ClipboardCrypto.KeyPairMaterial>? = null

    fun rotate(deviceId: String): String = lock.withLock {
        ensureKeyPair()
        SecretAvailability.requireAvailable(BaseAppSettings.KEY_CLIPBOARD_PRIVATE_KEY)
        E2eeKeyRotator(
            writePrivate = { FileApexServices.settings.clipboard.setPrivateKeyBase64(it) },
            keepIdentity = { id, key -> com.fileapex.data.identity.keepIdentityAcrossRotation(id, key) }
        ).rotate(deviceId).also { cached = null }
    }

    fun ensureKeyPair(): ClipboardCrypto.KeyPairMaterial = lock.withLock {
        val stored = FileApexServices.settings.clipboard.privateKeyBase64().trim()
        if (stored.isNotEmpty()) {
            cached?.takeIf { it.first == stored }?.let { return@withLock it.second }
            val privateKey = ClipboardCrypto.decodeKey(stored, "private key")
            return@withLock ClipboardCrypto.KeyPairMaterial(
                privateKey = privateKey,
                publicKey = ClipboardCrypto.publicKeyFromPrivate(privateKey)
            ).also { cached = stored to it }
        }
        // The device id comes from this key; a key that exists but cannot be opened right now must not be replaced.
        SecretAvailability.requireAvailable(BaseAppSettings.KEY_CLIPBOARD_PRIVATE_KEY)
        val generated = ClipboardCrypto.generateKeyPair()
        FileApexServices.settings.clipboard.setPrivateKeyBase64(Base64Std.encode(generated.privateKey))
        generated
    }
}
