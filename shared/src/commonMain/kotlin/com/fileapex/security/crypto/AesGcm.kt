package com.fileapex.security.crypto

/**
 * AES-256-GCM with a 12 byte nonce and a 16 byte tag appended to the ciphertext. The caller owns nonce uniqueness:
 * a nonce must never repeat under one key.
 */
object AesGcm {
    const val KEY_BYTES = 32
    const val NONCE_BYTES = 12
    const val TAG_BYTES = 16

    /** Ciphertext followed by the tag, for [length] bytes of [data] from [offset]. */
    fun seal(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ByteArray {
        checkInputs(key, nonce, data, offset, length)
        return platformAesGcmSeal(key, nonce, aad, data, offset, length)
    }

    /** The plain text of [length] bytes of ciphertext and tag from [offset]; [CryptoException] when the tag does not verify. */
    fun open(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ByteArray {
        checkInputs(key, nonce, data, offset, length)
        if (length < TAG_BYTES) throw CryptoException("sealed data is shorter than the tag")
        return platformAesGcmOpen(key, nonce, aad, data, offset, length)
    }

    private fun checkInputs(key: ByteArray, nonce: ByteArray, data: ByteArray, offset: Int, length: Int) {
        require(key.size == KEY_BYTES) { "AES-256 key must be $KEY_BYTES bytes" }
        require(nonce.size == NONCE_BYTES) { "GCM nonce must be $NONCE_BYTES bytes" }
        require(offset >= 0 && length >= 0 && offset + length <= data.size) { "range outside the buffer" }
    }
}

internal expect fun platformAesGcmSeal(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int, length: Int): ByteArray

internal expect fun platformAesGcmOpen(key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, offset: Int, length: Int): ByteArray
