package com.fileapex.data.db.seal

import kotlin.concurrent.Volatile
import com.fileapex.util.Base64Std
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.platform.currentTimeMillis
import com.fileapex.concurrent.withLock
import com.fileapex.concurrent.Lock
import com.fileapex.security.wipe
import com.fileapex.data.settings.BaseAppSettings
import com.fileapex.data.settings.SecretAvailability
import com.fileapex.data.settings.SecretUnavailableException
import com.fileapex.di.FileApexServices
import com.fileapex.util.cancellableCatching

/**
 * The database field key. A key that exists but cannot be opened right now is never replaced (that would make everything
 * sealed with it unreadable), and a new key the platform vault could not store yet is not used (it would be lost on
 * restart). Without a key the sealed columns are locked, not written in clear text; the lookup is tried again every few
 * seconds, so a keychain that unlocks later is picked up in the same run.
 */
object DbFieldKeys {
    private const val RETRY_MS = 5_000L
    private val lock = Lock()
    @Volatile private var current: FieldSealer? = null
    @Volatile private var lastTryMs = 0L

    fun sealer(): FieldSealer? {
        current?.let { return it }
        val now = currentTimeMillis()
        if (now - lastTryMs < RETRY_MS) return null
        return lock.withLock {
            current?.let { return@withLock it }
            if (currentTimeMillis() - lastTryMs < RETRY_MS) return@withLock null
            lastTryMs = currentTimeMillis()
            current = load()
            current
        }
    }

    private fun load(): FieldSealer? {
        val settings = FileApexServices.settings
        val stored = cancellableCatching("DbFieldKeys load") { Base64Std.decode(settings.localKeys.dbFieldKeyBase64()) }.getOrNull()
        if (stored != null && stored.size == FieldSealer.KEY_BYTES) return FieldSealer(stored).also { stored.wipe() }
        try {
            SecretAvailability.requireAvailable(BaseAppSettings.KEY_DB_FIELD_KEY)
        } catch (_: SecretUnavailableException) {
            println("DbFieldKeys: the stored key cannot be opened right now; the database stays locked")
            return null
        }
        val fresh = secureRandomBytes(FieldSealer.KEY_BYTES)
        settings.localKeys.setDbFieldKeyBase64(Base64Std.encode(fresh))
        if (!settings.localKeys.dbFieldKeyIsStored()) {
            println("DbFieldKeys: the new key could not be stored yet; the database stays locked")
            return null
        }
        return FieldSealer(fresh).also { fresh.wipe() }
    }
}
