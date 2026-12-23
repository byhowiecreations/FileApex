package com.fileapex.platform

import com.fileapex.domain.backup.BackupConfig

actual fun backupSupported(): Boolean = false

actual fun backupStateDirectory(): String = ""

actual object BackupScheduler {
    actual fun apply(config: BackupConfig) {}

    actual fun runNow(config: BackupConfig) {}
}
