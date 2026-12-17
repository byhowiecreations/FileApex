package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The key that seals database fields and the key that signs diagnostics, both kept sealed by the platform store. */
class LocalKeySettings(private val store: SettingsKvStore) {
    private val diagnosticsKey = MutableStateFlow(store.getString(BaseAppSettings.KEY_DIAGNOSTICS_PRIVATE_KEY, ""))

    fun dbFieldKeyBase64(): String = store.getString(BaseAppSettings.KEY_DB_FIELD_KEY, "")

    fun setDbFieldKeyBase64(value: String) = store.putString(BaseAppSettings.KEY_DB_FIELD_KEY, value.trim())

    fun dbFieldKeyIsStored(): Boolean = (store as? SealingKvStore)?.isPendingSeal(BaseAppSettings.KEY_DB_FIELD_KEY) != true

    fun diagnosticsPrivateKeyBase64(): String = diagnosticsKey.value

    fun setDiagnosticsPrivateKeyBase64(value: String) {
        val cleaned = value.trim()
        store.putString(BaseAppSettings.KEY_DIAGNOSTICS_PRIVATE_KEY, cleaned)
        diagnosticsKey.value = cleaned
    }

    fun forgetInMemory() {
        diagnosticsKey.value = ""
    }
}
