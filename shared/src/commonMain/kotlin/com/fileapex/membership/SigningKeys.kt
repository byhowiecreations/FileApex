package com.fileapex.membership

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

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

    fun encode(key: PublicKey): String = Base64.getEncoder().encodeToString(key.encoded)

    fun decode(spkiBase64: String): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(spkiBase64)))

    /** The SubjectPublicKeyInfo of an Ed25519 public key, as the chain stores keys. */
    fun encodeEd25519(raw: ByteArray): String {
        require(raw.size == 32) { "an Ed25519 public key is 32 bytes" }
        return Base64.getEncoder().encodeToString(ED25519_SPKI_PREFIX + raw)
    }

    /** The algorithm of a stored key, or null when it is neither an Ed25519 key nor a P-256 key that parses. */
    fun algorithmOf(spkiBase64: String): KeyAlgorithm? = try {
        val der = Base64.getDecoder().decode(spkiBase64)
        if (der.size == ED25519_SPKI_PREFIX.size + 32 && der.copyOfRange(0, ED25519_SPKI_PREFIX.size).contentEquals(ED25519_SPKI_PREFIX)) {
            KeyAlgorithm.ED25519
        } else {
            (decode(spkiBase64) as? java.security.interfaces.ECPublicKey)?.takeIf { it.params.order.bitLength() == 256 }?.let { KeyAlgorithm.EC_P256 }
        }
    } catch (_: java.security.GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** True when [signatureBase64] is [algorithmOf] [keyBase64]'s signature over [bytes]. */
    fun verify(keyBase64: String, bytes: ByteArray, signatureBase64: String): Boolean = try {
        val signature = Base64.getDecoder().decode(signatureBase64)
        when (algorithmOf(keyBase64)) {
            KeyAlgorithm.ED25519 -> ed25519Verify(Base64.getDecoder().decode(keyBase64).copyOfRange(ED25519_SPKI_PREFIX.size, ED25519_SPKI_PREFIX.size + 32), bytes, signature)
            KeyAlgorithm.EC_P256 -> Signature.getInstance(EcEventSigner.ALGORITHM).run {
                initVerify(decode(keyBase64))
                update(bytes)
                verify(signature)
            }
            null -> false
        }
    } catch (_: java.security.GeneralSecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    /** SHA-256 of the SubjectPublicKeyInfo as lowercase hex, the same value as the TLS pin of that key. */
    fun pin(spkiBase64: String): String =
        MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(spkiBase64)).joinToString("") { "%02x".format(it) }
}

/** Signs as one device. The app backs this with the device signing key ([com.fileapex.security.tls.SigningKeyStore]); tests use a generated key. */
interface EventSigner {
    val deviceId: String
    val publicKey: String
    fun sign(bytes: ByteArray): String
}

class EcEventSigner(
    override val deviceId: String,
    private val privateKey: PrivateKey,
    publicKey: PublicKey
) : EventSigner {
    override val publicKey: String = MembershipKeys.encode(publicKey)

    override fun sign(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(Signature.getInstance(ALGORITHM).run { initSign(privateKey); update(bytes); sign() })

    internal companion object {
        const val ALGORITHM = "SHA256withECDSA"
    }
}

/** Signs as one device with an Ed25519 key kept as its 32 byte seed. */
class Ed25519EventSigner(override val deviceId: String, private val seed: ByteArray) : EventSigner {
    override val publicKey: String = MembershipKeys.encodeEd25519(com.fileapex.drop.ed25519PublicKey(seed))

    override fun sign(bytes: ByteArray): String = Base64.getEncoder().encodeToString(ed25519Sign(seed, bytes))
}
