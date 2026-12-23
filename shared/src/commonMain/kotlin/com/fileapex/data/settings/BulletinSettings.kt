package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class BulletinSettings(private val store: SettingsKvStore) {
    fun deltaCursor(deviceId: String): Long = store.getLong(DELTA_CURSOR_PREFIX + deviceId, 0L)

    fun setDeltaCursor(deviceId: String, cursor: Long) = store.putLong(DELTA_CURSOR_PREFIX + deviceId, cursor)

    fun hasBackfilled(): Boolean = store.keys(DELTA_CURSOR_PREFIX).any { store.getLong(it, 0L) > 0L }

    fun restartDeltaCursorsAt(cursor: Long) = store.keys(DELTA_CURSOR_PREFIX).forEach { store.putLong(it, cursor) }

    fun clearDeltaCursors() = store.keys(DELTA_CURSOR_PREFIX).forEach(store::remove)

    private val seenAt = MutableStateFlow(store.getLong("bulletin_seen_at", 0L))
    val seenAtEpochMs: StateFlow<Long> = seenAt.asStateFlow()

    fun setSeenAt(epochMs: Long) {
        store.putLong("bulletin_seen_at", epochMs)
        seenAt.value = epochMs
    }

    private val purgeFlow = MutableStateFlow(
        BulletinRemoteFilePurgePreference.fromStorage(store.getString(BaseAppSettings.KEY_BULLETIN_REMOTE_FILE_PURGE, ""))
    )
    val remoteFilePurgePreference: StateFlow<BulletinRemoteFilePurgePreference> = purgeFlow.asStateFlow()

    fun setRemoteFilePurgePreference(preference: BulletinRemoteFilePurgePreference) {
        store.putString(BaseAppSettings.KEY_BULLETIN_REMOTE_FILE_PURGE, preference.name)
        purgeFlow.value = preference
    }

    fun forgetInMemory() {
        seenAt.value = 0L
        purgeFlow.value = BulletinRemoteFilePurgePreference.UNCONFIGURED
    }

    private companion object {
        const val DELTA_CURSOR_PREFIX = "bulletin_delta_cursor_"
    }
}
