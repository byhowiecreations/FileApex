package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Iroh switches; the relay address has its own store. */
class IrohSwitches(private val store: SettingsKvStore) {
    private val irohEnabledFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_IROH_ENABLED, false)
    )

    private val irohRestWhenIdleFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_IROH_REST_WHEN_IDLE, true)
    )

    private val irohAdvancedDebugFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_IROH_ADVANCED_DEBUG, false)
    )

    val enabled: StateFlow<Boolean> = irohEnabledFlow.asStateFlow()

    val advancedDebug: StateFlow<Boolean> = irohAdvancedDebugFlow.asStateFlow()

    val restWhenIdle: StateFlow<Boolean> = irohRestWhenIdleFlow.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_IROH_ENABLED, enabled)
        irohEnabledFlow.value = enabled
    }

    fun setRestWhenIdle(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_IROH_REST_WHEN_IDLE, enabled)
        irohRestWhenIdleFlow.value = enabled
    }

    fun setAdvancedDebug(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_IROH_ADVANCED_DEBUG, enabled)
        irohAdvancedDebugFlow.value = enabled
    }

    fun secretKeyBase64(): String = store.getString(BaseAppSettings.KEY_IROH_SECRET_KEY, "")

    fun setSecretKeyBase64(value: String) {
        store.putString(BaseAppSettings.KEY_IROH_SECRET_KEY, value.trim())
    }

    fun peersJson(): String = store.getString(BaseAppSettings.KEY_IROH_PEERS, "")

    fun setPeersJson(value: String) {
        store.putString(BaseAppSettings.KEY_IROH_PEERS, value)
    }

    fun forgetInMemory() {
        irohEnabledFlow.value = false
        irohAdvancedDebugFlow.value = false
        irohRestWhenIdleFlow.value = true
    }
}
