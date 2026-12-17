package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the file explorer and the device list are laid out. */
class ExplorerSettings(private val store: SettingsKvStore) {
    private val explorerSplitFractionFlow = MutableStateFlow(
        (store.getString(BaseAppSettings.KEY_EXPLORER_SPLIT_FRACTION, "").toFloatOrNull() ?: 0.38f).coerceIn(0.20f, 0.70f)
    )

    val splitFraction: StateFlow<Float> = explorerSplitFractionFlow.asStateFlow()

    private val explorerSplitEnabledFlow = MutableStateFlow(
        store.getString(BaseAppSettings.KEY_EXPLORER_SPLIT_ENABLED, "true") != "false"
    )

    val splitEnabled: StateFlow<Boolean> = explorerSplitEnabledFlow.asStateFlow()

    private val explorerViewModeFlow = MutableStateFlow(
        ExplorerViewMode.fromStorage(store.getString(BaseAppSettings.KEY_EXPLORER_VIEW_MODE, ExplorerViewMode.List.name))
    )

    private val devicesViewModeFlow = MutableStateFlow(
        ExplorerViewMode.fromStorage(store.getString(BaseAppSettings.KEY_DEVICES_VIEW_MODE, ExplorerViewMode.List.name))
    )

    private val explorerSortFlow = MutableStateFlow(ExplorerSort.fromStorage(store.getString(BaseAppSettings.KEY_EXPLORER_SORT, "")))

    private val explorerShowHiddenFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_EXPLORER_SHOW_HIDDEN, false))

    private val explorerGridSizeFlow = MutableStateFlow(ExplorerGridSize.fromStorage(store.getString(BaseAppSettings.KEY_EXPLORER_GRID_SIZE, "")))

    val viewMode: StateFlow<ExplorerViewMode> = explorerViewModeFlow.asStateFlow()

    val sort: StateFlow<ExplorerSort> = explorerSortFlow.asStateFlow()

    val showHidden: StateFlow<Boolean> = explorerShowHiddenFlow.asStateFlow()

    val gridSize: StateFlow<ExplorerGridSize> = explorerGridSizeFlow.asStateFlow()

    val devicesViewMode: StateFlow<ExplorerViewMode> = devicesViewModeFlow.asStateFlow()

    fun setSplitFraction(fraction: Float, persist: Boolean = true) {
        val clamped = fraction.coerceIn(0.20f, 0.70f)
        explorerSplitFractionFlow.value = clamped
        if (persist) store.putString(BaseAppSettings.KEY_EXPLORER_SPLIT_FRACTION, clamped.toString())
    }

    fun setSplitEnabled(enabled: Boolean) {
        explorerSplitEnabledFlow.value = enabled
        store.putString(BaseAppSettings.KEY_EXPLORER_SPLIT_ENABLED, enabled.toString())
    }

    fun setViewMode(mode: ExplorerViewMode) {
        store.putString(BaseAppSettings.KEY_EXPLORER_VIEW_MODE, mode.name)
        explorerViewModeFlow.value = mode
    }

    fun setSort(sort: ExplorerSort) {
        store.putString(BaseAppSettings.KEY_EXPLORER_SORT, sort.toStorage())
        explorerSortFlow.value = sort
    }

    fun setShowHidden(show: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_EXPLORER_SHOW_HIDDEN, show)
        explorerShowHiddenFlow.value = show
    }

    fun setGridSize(size: ExplorerGridSize) {
        store.putString(BaseAppSettings.KEY_EXPLORER_GRID_SIZE, size.name)
        explorerGridSizeFlow.value = size
    }

    fun setDevicesViewMode(mode: ExplorerViewMode) {
        store.putString(BaseAppSettings.KEY_DEVICES_VIEW_MODE, mode.name)
        devicesViewModeFlow.value = mode
    }

    fun forgetInMemory() {
        explorerSplitFractionFlow.value = 0.38f
        explorerSplitEnabledFlow.value = true
        explorerViewModeFlow.value = ExplorerViewMode.List
        devicesViewModeFlow.value = ExplorerViewMode.List
        explorerSortFlow.value = ExplorerSort.fromStorage("")
        explorerShowHiddenFlow.value = false
        explorerGridSizeFlow.value = ExplorerGridSize.fromStorage("")
    }
}
