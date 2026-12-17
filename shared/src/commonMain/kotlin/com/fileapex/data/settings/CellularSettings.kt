package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether transfers may use mobile data, and the prompts that asked about it. */
class CellularSettings(private val store: SettingsKvStore) {
    private val deviceDetailsAllowOverCellularFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_DEVICE_DETAILS_ALLOW_CELLULAR, false)
    )

    private val cellularEnabledFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_CELLULAR_ENABLED, false)
    )

    private val cellularSendPromptAcknowledgedFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_CELLULAR_SEND_PROMPT_ACK, false)
    )

    private val cellularReceivePromptAcknowledgedFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_CELLULAR_RECEIVE_PROMPT_ACK, false)
    )

    val deviceDetailsAllowOverCellular: StateFlow<Boolean> =
        deviceDetailsAllowOverCellularFlow.asStateFlow()

    val enabled: StateFlow<Boolean> = cellularEnabledFlow.asStateFlow()

    val sendPromptAcknowledged: StateFlow<Boolean> =
        cellularSendPromptAcknowledgedFlow.asStateFlow()

    val receivePromptAcknowledged: StateFlow<Boolean> =
        cellularReceivePromptAcknowledgedFlow.asStateFlow()

    fun setDeviceDetailsAllowOverCellular(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_DEVICE_DETAILS_ALLOW_CELLULAR, enabled)
        deviceDetailsAllowOverCellularFlow.value = enabled
    }

    fun setEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_CELLULAR_ENABLED, enabled)
        cellularEnabledFlow.value = enabled
    }

    fun setSendPromptAcknowledged(acknowledged: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_CELLULAR_SEND_PROMPT_ACK, acknowledged)
        cellularSendPromptAcknowledgedFlow.value = acknowledged
    }

    fun setReceivePromptAcknowledged(acknowledged: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_CELLULAR_RECEIVE_PROMPT_ACK, acknowledged)
        cellularReceivePromptAcknowledgedFlow.value = acknowledged
    }

    fun forgetInMemory() {
        deviceDetailsAllowOverCellularFlow.value = false
        cellularEnabledFlow.value = false
        cellularSendPromptAcknowledgedFlow.value = false
        cellularReceivePromptAcknowledgedFlow.value = false
    }
}
