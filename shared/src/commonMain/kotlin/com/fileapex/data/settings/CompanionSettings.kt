package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class CompanionSettings(private val store: SettingsKvStore) {
    private val deviceIdFlow = MutableStateFlow(store.getString(KEY_DEVICE_ID, ""))
    val deviceId: StateFlow<String> = deviceIdFlow.asStateFlow()

    fun setDeviceId(id: String) {
        deviceIdFlow.value = id
        store.putString(KEY_DEVICE_ID, id)
    }

    /** Forgets the choice in memory only; the wipe that calls this clears the store itself. */
    fun forgetInMemory() {
        deviceIdFlow.value = ""
    }

    private companion object {
        const val KEY_DEVICE_ID = "companion_device_id"
    }
}
