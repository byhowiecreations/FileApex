package com.fileapex.membership

import com.fileapex.util.Base64Std


object E2eeKeys {
    private const val KEY_BYTES = 32

    /** An E2EE public key is 32 bytes of standard base64. */
    fun wellFormed(keyBase64: String): Boolean =
        try {
            Base64Std.decode(keyBase64).size == KEY_BYTES
        } catch (_: IllegalArgumentException) {
            false
        }
}
