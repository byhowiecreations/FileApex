package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Tailscale switch and auth key. */
class TailscaleSettings(private val store: SettingsKvStore) {
    private val tailscaleSetupExpandedFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_TAILSCALE_SETUP_EXPANDED, false)
    )

    private val tailscaleEnabledFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_TAILSCALE_ENABLED, false)
    )

    private val tailscaleAuthKeyFlow = MutableStateFlow(
        store.getString(BaseAppSettings.KEY_TAILSCALE_AUTH_KEY, "")
    )

    private val tailscaleAuthKeyFingerprintFlow = MutableStateFlow(
        store.getString(BaseAppSettings.KEY_TAILSCALE_AUTH_KEY_FINGERPRINT, "")
    )

    val setupExpanded: StateFlow<Boolean> = tailscaleSetupExpandedFlow.asStateFlow()

    val enabled: StateFlow<Boolean> = tailscaleEnabledFlow.asStateFlow()

    val authKey: StateFlow<String> = tailscaleAuthKeyFlow.asStateFlow()

    val authKeyFingerprint: StateFlow<String> = tailscaleAuthKeyFingerprintFlow.asStateFlow()

    fun setSetupExpanded(expanded: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_TAILSCALE_SETUP_EXPANDED, expanded)
        tailscaleSetupExpandedFlow.value = expanded
    }

    fun setEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_TAILSCALE_ENABLED, enabled)
        tailscaleEnabledFlow.value = enabled
    }

    fun setAuthKey(authKey: String) {
        store.putString(BaseAppSettings.KEY_TAILSCALE_AUTH_KEY, authKey)
        tailscaleAuthKeyFlow.value = authKey
    }

    fun setAuthKeyFingerprint(fingerprint: String) {
        store.putString(BaseAppSettings.KEY_TAILSCALE_AUTH_KEY_FINGERPRINT, fingerprint)
        tailscaleAuthKeyFingerprintFlow.value = fingerprint
    }

    fun forgetInMemory() {
        tailscaleSetupExpandedFlow.value = false
        tailscaleEnabledFlow.value = false
        tailscaleAuthKeyFlow.value = ""
        tailscaleAuthKeyFingerprintFlow.value = ""
    }
}
