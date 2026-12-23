package com.fileapex.platform

import com.fileapex.util.Base64Std
import com.fileapex.util.cancellableCatching

actual fun decodeBase64Bytes(encoded: String): ByteArray? =
    cancellableCatching("Base64Bytes decodeBase64Bytes") { Base64Std.decode(encoded.trim()) }.getOrNull()
