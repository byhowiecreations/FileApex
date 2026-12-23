package com.fileapex.security

import com.fileapex.domain.clipboard.ClipboardCrypto
import com.fileapex.security.crypto.AesGcm
import com.fileapex.security.crypto.constantTimeEquals
import com.fileapex.security.crypto.hmacSha256
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.security.crypto.sha256
import com.fileapex.util.Base64Std

/**
 * The `v3` lock of a pair of devices. Its root comes from X25519 and a random pair secret that only ever travels over
 * post-quantum TLS, so an attacker must break both. The root is what a device stores: it stays valid for reading when an
 * X25519 key is replaced, without keeping the old private key. Messages, proofs and Device Details each use a key of their own.
 */
object PairLock {
    const val SECRET_BYTES = 32
    private const val ID_BYTES = 8
    private const val PREFIX = "v3."
    private const val ROOT_INFO = "FileApex-PairRoot-v3"
    private const val MESSAGE_INFO = "FileApex-E2EE-v3"
    private const val PROOF_INFO = "FileApex-PairProof-v3"
    private val ID_FORMAT = Regex("[0-9a-f]{${ID_BYTES * 2}}")

    fun newId(): String = secureRandomBytes(ID_BYTES).toHexString()

    fun isId(text: String): Boolean = ID_FORMAT.matches(text)

    /** Changes when either device's X25519 key does, which is when a pair needs a new secret. */
    fun keysTag(publicKeyA: String, publicKeyB: String): String =
        sha256(listOf(publicKeyA.trim(), publicKeyB.trim()).sorted().joinToString("|").encodeToByteArray()).copyOf(ID_BYTES).toHexString()

    fun root(localPrivateKey: ByteArray, peerPublicKey: ByteArray, deviceIdA: String, deviceIdB: String, secret: ByteArray): ByteArray {
        require(secret.size == SECRET_BYTES) { "Invalid pair secret length" }
        return E2eePrimitives.x25519SharedSecret(localPrivateKey, peerPublicKey).useAndWipe { shared ->
            (shared + secret).useAndWipe { derive(it, salt(deviceIdA, deviceIdB), ROOT_INFO) }
        }
    }

    fun seal(root: ByteArray, secretId: String, plaintext: ByteArray, from: String, to: String, context: String): String {
        val nonce = secureRandomBytes(AesGcm.NONCE_BYTES)
        val sealed = derive(root, salt(from, to), MESSAGE_INFO).useAndWipe { AesGcm.seal(it, nonce, boundData(secretId, from, to, context), plaintext) }
        return envelope(secretId, Base64Std.encode(nonce + sealed))
    }

    fun open(root: ByteArray, sealed: String, from: String, to: String, context: String): ByteArray {
        val payload = Base64Std.decode(body(sealed))
        require(payload.size > AesGcm.NONCE_BYTES) { "Sealed message too short" }
        return derive(root, salt(from, to), MESSAGE_INFO).useAndWipe {
            AesGcm.open(it, payload.copyOf(AesGcm.NONCE_BYTES), boundData(secretIdOf(sealed).orEmpty(), from, to, context), payload, AesGcm.NONCE_BYTES, payload.size - AesGcm.NONCE_BYTES)
        }
    }

    fun envelope(secretId: String, body: String): String = "$PREFIX$secretId.$body"

    fun body(sealed: String): String = sealed.removePrefix(PREFIX).substringAfter('.', "")

    /** The id of the secret a message was sealed under: null for an older format, empty for a damaged `v3` one. */
    fun secretIdOf(sealed: String): String? {
        if (!sealed.startsWith(PREFIX)) return null
        return sealed.removePrefix(PREFIX).substringBefore('.').takeIf { isId(it) && body(sealed).isNotEmpty() }.orEmpty()
    }

    /** Shows that [from] holds the root of [secretId] in [state], without showing the root. */
    fun proof(root: ByteArray, secretId: String, state: String, from: String, to: String): String =
        Base64Std.encode(tag(root, secretId, state, from, to))

    fun proves(root: ByteArray, secretId: String, state: String, from: String, to: String, proof: String): Boolean {
        val claimed = try {
            Base64Std.decode(proof)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return constantTimeEquals(tag(root, secretId, state, from, to), claimed)
    }

    private fun tag(root: ByteArray, secretId: String, state: String, from: String, to: String): ByteArray =
        derive(root, salt(from, to), PROOF_INFO).useAndWipe {
            hmacSha256(it, "FileApex-PairSecret-v3|$secretId|$state|${from.trim()}|${to.trim()}".encodeToByteArray())
        }

    private fun boundData(secretId: String, from: String, to: String, context: String): ByteArray =
        "FileApex-E2EE-v3|$secretId|${from.trim()}|${to.trim()}|$context".encodeToByteArray()

    private fun salt(a: String, b: String): ByteArray = ClipboardCrypto.pairSalt(a, b).encodeToByteArray()

    private fun derive(ikm: ByteArray, salt: ByteArray, info: String): ByteArray = E2eePrimitives.hkdfSha256(ikm, salt, info.encodeToByteArray(), 32)
}
