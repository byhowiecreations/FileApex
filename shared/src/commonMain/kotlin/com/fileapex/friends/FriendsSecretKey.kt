package com.fileapex.friends

import com.fileapex.data.settings.AppSettings
import com.fileapex.data.settings.BaseAppSettings
import com.fileapex.data.settings.SecretAvailability
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.util.Base64Std
import com.fileapex.util.cancellableCatching

/** The key friends know this device by, made on first use. Throws instead of making a new one while sealed settings cannot be read. */
internal fun storedFriendsKey(settings: AppSettings): ByteArray {
    val stored = cancellableCatching("reading the stored Friends key") { Base64Std.decode(settings.friends.secretKeyBase64()) }.getOrNull()
    if (stored != null && stored.size == 32) return stored
    SecretAvailability.requireAvailable(BaseAppSettings.KEY_FRIENDS_SECRET_KEY)
    val fresh = secureRandomBytes(32)
    settings.friends.setSecretKeyBase64(Base64Std.encode(fresh))
    return fresh
}
