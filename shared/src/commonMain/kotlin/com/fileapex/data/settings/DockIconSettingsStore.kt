package com.fileapex.data.settings

import com.fileapex.platform.DockProgressStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Mac Dock icon choices: whether it shows status at all (off until turned on) and how a transfer is drawn. */
class DockIconSettingsStore(private val store: SettingsKvStore) {
    private val enabledSetting = BooleanSetting(store, BaseAppSettings.KEY_DOCK_ICON_ENABLED)
    private val styleFlow = MutableStateFlow(readStyle())

    val enabled: StateFlow<Boolean> = enabledSetting.flow
    val style: StateFlow<DockProgressStyle> = styleFlow.asStateFlow()

    fun setEnabled(value: Boolean) = enabledSetting.set(value)

    fun setStyle(value: DockProgressStyle) {
        store.putString(BaseAppSettings.KEY_DOCK_ICON_STYLE, value.storageKey)
        styleFlow.value = value
    }

    fun forgetInMemory() {
        enabledSetting.forget()
        styleFlow.value = DockProgressStyle.Bar
    }

    private fun readStyle() = DockProgressStyle.fromStorage(store.getString(BaseAppSettings.KEY_DOCK_ICON_STYLE, ""))
}
