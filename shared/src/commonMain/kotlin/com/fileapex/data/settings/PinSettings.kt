package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Browse PIN: whether it is required, the code, the lockout and the idle timeout. */
class PinSettings(private val store: SettingsKvStore) {
    private val pinRequired = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_PIN_REQUIRED, false))

    private val pin = MutableStateFlow(store.getString(BaseAppSettings.KEY_DEVICE_PIN, ""))

    private val pinLockout = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_PIN_LOCKOUT, false))

    private val pinIdle = MutableStateFlow(
        PinIdleTimeout.fromStorage(store.getString(BaseAppSettings.KEY_PIN_IDLE_TIMEOUT, PinIdleTimeout.DEFAULT.name))
    )

    val requiredEnabled: StateFlow<Boolean> = pinRequired.asStateFlow()

    val devicePin: StateFlow<String> = pin.asStateFlow()

    val lockoutEnabled: StateFlow<Boolean> = pinLockout.asStateFlow()

    val idleTimeout: StateFlow<PinIdleTimeout> = pinIdle.asStateFlow()

    fun setRequiredEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_PIN_REQUIRED, enabled)
        pinRequired.value = enabled
    }

    fun setDevicePin(pinValue: String) {
        val cleaned = pinValue.filter { it.isDigit() }.take(8)
        store.putString(BaseAppSettings.KEY_DEVICE_PIN, cleaned)
        pin.value = cleaned
    }

    fun setLockoutEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_PIN_LOCKOUT, enabled)
        pinLockout.value = enabled
    }

    fun setIdleTimeout(timeout: PinIdleTimeout) {
        store.putString(BaseAppSettings.KEY_PIN_IDLE_TIMEOUT, timeout.name)
        pinIdle.value = timeout
    }

    fun forgetInMemory() {
        pinRequired.value = false
        pin.value = ""
        pinLockout.value = false
        pinIdle.value = PinIdleTimeout.DEFAULT
    }
}
