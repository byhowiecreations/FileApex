package com.fileapex.security

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters

internal actual object E2eePrimitives {
    actual fun x25519SharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray {
        val agreement = X25519Agreement()
        agreement.init(X25519PrivateKeyParameters(privateKey, 0))
        val shared = ByteArray(agreement.agreementSize)
        agreement.calculateAgreement(X25519PublicKeyParameters(peerPublicKey, 0), shared, 0)
        return shared
    }

    actual fun x25519PublicKey(privateKey: ByteArray): ByteArray {
        val publicKey = ByteArray(org.bouncycastle.math.ec.rfc7748.X25519.POINT_SIZE)
        org.bouncycastle.math.ec.rfc7748.X25519.generatePublicKey(privateKey, 0, publicKey, 0)
        return publicKey
    }

    actual fun x25519PrivateKey(): ByteArray {
        val generator = org.bouncycastle.crypto.generators.X25519KeyPairGenerator()
        generator.init(org.bouncycastle.crypto.params.X25519KeyGenerationParameters(java.security.SecureRandom()))
        return (generator.generateKeyPair().private as X25519PrivateKeyParameters).encoded
    }

    actual fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 0..MAX_HKDF_OUTPUT_BYTES) { "hkdf output length out of range" }
        val okm = ByteArray(length)
        val generator = HKDFBytesGenerator(SHA256Digest())
        generator.init(HKDFParameters(ikm, salt.takeIf { it.isNotEmpty() }, info))
        generator.generateBytes(okm, 0, length)
        return okm
    }

    private const val MAX_HKDF_OUTPUT_BYTES = 255 * 32
}
