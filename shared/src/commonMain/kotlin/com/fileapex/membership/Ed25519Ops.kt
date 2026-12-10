package com.fileapex.membership

/** Ed25519 with raw 32 byte seeds, 32 byte public keys and 64 byte signatures. */
expect fun ed25519Sign(seed: ByteArray, message: ByteArray): ByteArray

expect fun ed25519Verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean
