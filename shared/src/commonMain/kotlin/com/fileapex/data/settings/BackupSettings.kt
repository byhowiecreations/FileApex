package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.fileapex.domain.backup.BackupConfig
import com.fileapex.platform.BackupScheduler

/** The scheduled backup to another device. Every change, and a reset, tells the scheduler. */
class BackupSettings(private val store: SettingsKvStore) {
    private val configFlow = MutableStateFlow(BackupConfig.decode(store.getString(BaseAppSettings.KEY_BACKUP_CONFIG, "")))

    val config: StateFlow<BackupConfig> = configFlow.asStateFlow()

    fun updateConfig(transform: (BackupConfig) -> BackupConfig) {
        val next = transform(configFlow.value)
        configFlow.value = next
        store.putString(BaseAppSettings.KEY_BACKUP_CONFIG, next.encode())
        BackupScheduler.apply(next)
    }

    fun forgetInMemory() {
        configFlow.value = BackupConfig()
        BackupScheduler.apply(configFlow.value)
    }
}
