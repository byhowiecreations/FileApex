package com.fileapex.membership

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/** BouncyCastle's lightweight API: the JDK and Android providers cannot be relied on for Ed25519 down to Android 8. */
actual fun ed25519Sign(seed: ByteArray, message: ByteArray): ByteArray {
    require(seed.size == 32) { "an Ed25519 seed is 32 bytes" }
    return Ed25519Signer().run {
        init(true, Ed25519PrivateKeyParameters(seed, 0))
        update(message, 0, message.size)
        generateSignature()
    }
}

actual fun ed25519Verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
    if (publicKey.size != 32 || signature.size != 64) return false
    return Ed25519Signer().run {
        init(false, Ed25519PublicKeyParameters(publicKey, 0))
        update(message, 0, message.size)
        verifySignature(signature)
    }
}
