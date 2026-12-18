package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Google Drive relay: switch, size limit, purge and encryption choices. */
class DriveRelaySettings(private val store: SettingsKvStore) {
    private val googleDriveRelayEnabledFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_GOOGLE_DRIVE_RELAY, false)
    )

    private val driveRelayMaxMbFlow = MutableStateFlow(
        DriveRelayMaxMb.fromStorage(store.getInt(BaseAppSettings.KEY_DRIVE_RELAY_MAX_MB, DriveRelayMaxMb.DEFAULT.megabytes))
    )

    private val drivePurgeAfter72HoursFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_DRIVE_PURGE_AFTER_72H, true)
    )

    private val driveRelayEncryptionFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_DRIVE_RELAY_ENCRYPTION, false)
    )

    private val driveRelayOptInPromptShownFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_DRIVE_RELAY_OPT_IN_PROMPT_SHOWN, false)
    )

    val enabled: StateFlow<Boolean> =
        googleDriveRelayEnabledFlow.asStateFlow()

    val maxMb: StateFlow<DriveRelayMaxMb> =
        driveRelayMaxMbFlow.asStateFlow()

    val purgeAfter72Hours: StateFlow<Boolean> =
        drivePurgeAfter72HoursFlow.asStateFlow()

    val encryptionEnabled: StateFlow<Boolean> =
        driveRelayEncryptionFlow.asStateFlow()

    val optInPromptShown: StateFlow<Boolean> =
        driveRelayOptInPromptShownFlow.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_GOOGLE_DRIVE_RELAY, enabled)
        googleDriveRelayEnabledFlow.value = enabled
    }

    fun setMaxMb(limit: DriveRelayMaxMb) {
        store.putInt(BaseAppSettings.KEY_DRIVE_RELAY_MAX_MB, limit.megabytes)
        driveRelayMaxMbFlow.value = limit
    }

    /** Relay sends that have not finished, as the text [com.fileapex.cloud.drive.DriveUploadJournal] keeps; empty when none. */
    fun pendingUploadsText(): String = store.getString(BaseAppSettings.KEY_DRIVE_RELAY_UPLOAD_JOBS, "")

    fun setPendingUploadsText(text: String) {
        if (text.isEmpty()) store.remove(BaseAppSettings.KEY_DRIVE_RELAY_UPLOAD_JOBS)
        else store.putString(BaseAppSettings.KEY_DRIVE_RELAY_UPLOAD_JOBS, text)
    }

    fun setEncryptionEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_DRIVE_RELAY_ENCRYPTION, enabled)
        driveRelayEncryptionFlow.value = enabled
    }

    fun setPurgeAfter72Hours(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_DRIVE_PURGE_AFTER_72H, enabled)
        drivePurgeAfter72HoursFlow.value = enabled
    }

    fun setOptInPromptShown(shown: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_DRIVE_RELAY_OPT_IN_PROMPT_SHOWN, shown)
        driveRelayOptInPromptShownFlow.value = shown
    }

    fun forgetInMemory() {
        googleDriveRelayEnabledFlow.value = false
        driveRelayMaxMbFlow.value = DriveRelayMaxMb.DEFAULT
        drivePurgeAfter72HoursFlow.value = true
        driveRelayEncryptionFlow.value = false
        driveRelayOptInPromptShownFlow.value = false
    }
}
