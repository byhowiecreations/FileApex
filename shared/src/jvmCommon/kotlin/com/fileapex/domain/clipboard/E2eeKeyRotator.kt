package com.fileapex.domain.clipboard

import java.util.Base64

/**
 * Swaps this device's E2EE key for a new one. The id stays: [keepIdentity] is called first, so a crash between the two
 * steps leaves the old key with a marker that names a key it does not match, which changes nothing. The old private
 * key is overwritten, not kept: messages sealed to it fail until the peer has the new public key from the chain.
 */
internal class E2eeKeyRotator(
    private val writePrivate: (String) -> Unit,
    private val keepIdentity: (deviceId: String, publicKeyBase64: String) -> Unit
) {
    /** Returns the new public key, base64. */
    fun rotate(deviceId: String): String {
        val generated = ClipboardCrypto.generateKeyPair()
        val published = generated.publicKeyBase64()
        keepIdentity(deviceId, published)
        writePrivate(Base64.getEncoder().encodeToString(generated.privateKey))
        return published
    }
}
