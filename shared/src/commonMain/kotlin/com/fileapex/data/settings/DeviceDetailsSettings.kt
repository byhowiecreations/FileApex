package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.fileapex.domain.diagnostics.DeviceDetailsDisplayPreferences

/** Which fields the device details page shows. */
class DeviceDetailsSettings(private val store: SettingsKvStore) {
    private val displayFlow = MutableStateFlow(
        DeviceDetailsDisplayPreferences.decode(store.getString(BaseAppSettings.KEY_DEVICE_DETAILS_DISPLAY, ""))
    )

    val displayPreferences: StateFlow<DeviceDetailsDisplayPreferences> = displayFlow.asStateFlow()

    fun setDisplayPreferences(preferences: DeviceDetailsDisplayPreferences) {
        val normalized = preferences.normalized()
        store.putString(BaseAppSettings.KEY_DEVICE_DETAILS_DISPLAY, DeviceDetailsDisplayPreferences.encode(normalized))
        displayFlow.value = normalized
    }

    fun forgetInMemory() {
        displayFlow.value = DeviceDetailsDisplayPreferences.defaults()
    }
}
