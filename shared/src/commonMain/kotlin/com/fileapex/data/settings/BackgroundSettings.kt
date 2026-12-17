package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the app restarts its sharing service and itself after a reboot. */
class BackgroundSettings(private val store: SettingsKvStore) {
    private val watchdogFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_SERVICE_WATCHDOG, true))
    private val autoLaunchFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_AUTO_LAUNCH_ON_REBOOT, true))

    val serviceWatchdog: StateFlow<Boolean> = watchdogFlow.asStateFlow()
    val autoLaunchOnReboot: StateFlow<Boolean> = autoLaunchFlow.asStateFlow()

    fun setServiceWatchdog(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_SERVICE_WATCHDOG, enabled)
        watchdogFlow.value = enabled
    }

    fun setAutoLaunchOnReboot(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_AUTO_LAUNCH_ON_REBOOT, enabled)
        autoLaunchFlow.value = enabled
    }

    fun forgetInMemory() {
        watchdogFlow.value = true
        autoLaunchFlow.value = true
    }
}
