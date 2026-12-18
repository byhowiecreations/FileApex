package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Desktop window layout, navigation position, design, start at sign-in and what the close button does. */
class DesktopSettings(private val store: SettingsKvStore) {
    private val desktopAutostartFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_DESKTOP_AUTOSTART, false))

    private val closeToTrayFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_DESKTOP_CLOSE_TO_TRAY, true))

    private val desktopLayout = MutableStateFlow(
        DesktopLayoutMode.fromStorage(store.getString(BaseAppSettings.KEY_DESKTOP_LAYOUT, DesktopLayoutMode.DEFAULT.name))
    )

    private val desktopNavPositionFlow = MutableStateFlow(
        DesktopNavPosition.fromStorage(store.getString(BaseAppSettings.KEY_DESKTOP_NAV_POSITION, DesktopNavPosition.DEFAULT.name))
    )

    private val desktopSplitFractionFlow = MutableStateFlow(
        (store.getString(BaseAppSettings.KEY_DESKTOP_SPLIT_FRACTION, "").toFloatOrNull() ?: 0.35f).coerceIn(0.20f, 0.65f)
    )

    val splitFraction: StateFlow<Float> = desktopSplitFractionFlow.asStateFlow()

    private val desktopUiStyleFlow = MutableStateFlow(
        DesktopUiStyle.fromStorage(store.getString(BaseAppSettings.KEY_DESKTOP_UI_STYLE, DesktopUiStyle.DEFAULT.name))
    )

    val autostart: StateFlow<Boolean> = desktopAutostartFlow.asStateFlow()

    /** True: the close button hides the window to the tray. False: it ends the window (the app quits, or the service keeps running). */
    val closeToTray: StateFlow<Boolean> = closeToTrayFlow.asStateFlow()

    val layoutMode: StateFlow<DesktopLayoutMode> = desktopLayout.asStateFlow()

    val navPosition: StateFlow<DesktopNavPosition> = desktopNavPositionFlow.asStateFlow()

    val uiStyle: StateFlow<DesktopUiStyle> = desktopUiStyleFlow.asStateFlow()

    fun setAutostart(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_DESKTOP_AUTOSTART, enabled)
        desktopAutostartFlow.value = enabled
    }

    fun setCloseToTray(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_DESKTOP_CLOSE_TO_TRAY, enabled)
        closeToTrayFlow.value = enabled
    }

    fun setLayoutMode(mode: DesktopLayoutMode) {
        store.putString(BaseAppSettings.KEY_DESKTOP_LAYOUT, mode.name)
        desktopLayout.value = mode
    }

    fun setNavPosition(position: DesktopNavPosition) {
        store.putString(BaseAppSettings.KEY_DESKTOP_NAV_POSITION, position.name)
        desktopNavPositionFlow.value = position
    }

    fun setSplitFraction(fraction: Float, persist: Boolean = true) {
        val clamped = fraction.coerceIn(0.20f, 0.65f)
        desktopSplitFractionFlow.value = clamped
        if (persist) store.putString(BaseAppSettings.KEY_DESKTOP_SPLIT_FRACTION, clamped.toString())
    }

    fun setUiStyle(style: DesktopUiStyle) {
        store.putString(BaseAppSettings.KEY_DESKTOP_UI_STYLE, style.name)
        desktopUiStyleFlow.value = style
    }

    fun forgetInMemory() {
        closeToTrayFlow.value = true
        desktopLayout.value = DesktopLayoutMode.DEFAULT
        desktopNavPositionFlow.value = DesktopNavPosition.DEFAULT
        desktopSplitFractionFlow.value = 0.35f
        desktopUiStyleFlow.value = DesktopUiStyle.DEFAULT
    }
}
