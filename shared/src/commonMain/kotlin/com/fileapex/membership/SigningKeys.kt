package com.fileapex.membership

import com.fileapex.util.Base64Std
import com.fileapex.security.crypto.EcdsaP256
import com.fileapex.security.crypto.EcdsaP256Signer
import com.fileapex.security.crypto.sha256

/**
 * Why a membership record was made. [USER_REMOVED] (Remove on a member) makes the named device let go of its cluster;
 * [LEFT_CLUSTER] is a device leaving on its own from Settings and wipes that device's own cluster.
 */
object MembershipReason {
    const val PAIRED = "paired"
    const val USER_REMOVED = "user_removed"
    const val LEFT_CLUSTER = "left_cluster"
    const val TLS_PIN = "tls_pin"
    const val KEY_COMMIT = "key_commit"
    const val KEY_ROTATE = "key_rotate"
    const val E2EE_KEY = "e2ee_key"
}

enum class KeyAlgorithm { EC_P256, ED25519 }

object MembershipKeys {
    private val ED25519_SPKI_PREFIX = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    /** A stored key is its SubjectPublicKeyInfo DER in base64. */
    fun encode(spki: ByteArray): String = Base64Std.encode(spki)

    /** The SubjectPublicKeyInfo of an Ed25519 public key, as the chain stores keys. */
    fun encodeEd25519(raw: ByteArray): String {
        require(raw.size == 32) { "an Ed25519 public key is 32 bytes" }
        return Base64Std.encode(ED25519_SPKI_PREFIX + raw)
    }

    /** The algorithm of a stored key, or null when it is neither an Ed25519 key nor a P-256 key that parses. */
    fun algorithmOf(spkiBase64: String): KeyAlgorithm? = try {
        val der = Base64Std.decode(spkiBase64)
        if (der.size == ED25519_SPKI_PREFIX.size + 32 && der.copyOfRange(0, ED25519_SPKI_PREFIX.size).contentEquals(ED25519_SPKI_PREFIX)) {
            KeyAlgorithm.ED25519
        } else {
            KeyAlgorithm.EC_P256.takeIf { EcdsaP256.isP256Spki(der) }
        }
    } catch (_: IllegalArgumentException) {
        null
    }

    /** True when [signatureBase64] is [algorithmOf] [keyBase64]'s signature over [bytes]. */
    fun verify(keyBase64: String, bytes: ByteArray, signatureBase64: String): Boolean = try {
        val signature = Base64Std.decode(signatureBase64)
        val spki = Base64Std.decode(keyBase64)
        when (algorithmOf(keyBase64)) {
            KeyAlgorithm.ED25519 -> ed25519Verify(spki.copyOfRange(ED25519_SPKI_PREFIX.size, ED25519_SPKI_PREFIX.size + 32), bytes, signature)
            KeyAlgorithm.EC_P256 -> EcdsaP256.verify(spki, bytes, signature)
            null -> false
        }
    } catch (_: IllegalArgumentException) {
        false
    }

    /** SHA-256 of the SubjectPublicKeyInfo as lowercase hex, the same value as the TLS pin of that key. */
    fun pin(spkiBase64: String): String =
        sha256(Base64Std.decode(spkiBase64)).toHexString()
}

/** Signs as one device. The app backs this with the device signing key ([com.fileapex.security.tls.SigningKeyStore]); tests use a generated key. */
interface EventSigner {
    val deviceId: String
    val publicKey: String
    fun sign(bytes: ByteArray): String
}

class EcEventSigner(override val deviceId: String, private val signer: EcdsaP256Signer) : EventSigner {
    override val publicKey: String = MembershipKeys.encode(signer.spki)

    override fun sign(bytes: ByteArray): String = Base64Std.encode(signer.sign(bytes))
}

/** Signs as one device with an Ed25519 key kept as its 32 byte seed. */
class Ed25519EventSigner(override val deviceId: String, private val seed: ByteArray) : EventSigner {
    override val publicKey: String = MembershipKeys.encodeEd25519(com.fileapex.drop.ed25519PublicKey(seed))

    override fun sign(bytes: ByteArray): String = Base64Std.encode(ed25519Sign(seed, bytes))
}
