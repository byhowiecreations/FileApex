package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** How a file drag anywhere on the desktop opens the Drop Files box. */
enum class DropFilesDragMode(val storageKey: String) {
    Off("off"),
    Instantly("instant"),
    OnShake("shake"),
    WithShift("shift");

    companion object {
        fun fromStorage(value: String): DropFilesDragMode = entries.firstOrNull { it.storageKey == value } ?: Off
    }
}

/** The desktop menu bar or tray menu: every device listed, or Clipboard, Browse and Drop Files buttons that open the device list. */
enum class TrayMenuStyle(val storageKey: String) {
    Full("full"),
    Simple("simple");

    companion object {
        fun fromStorage(value: String): TrayMenuStyle = entries.firstOrNull { it.storageKey == value } ?: Full
    }
}

/** The desktop Drop Files box choices and the tray menu built around it. Drag opening is off until the person turns it on. */
class DropFilesSettingsStore(private val store: SettingsKvStore) {
    private val modeFlow = MutableStateFlow(DropFilesDragMode.fromStorage(store.getString(BaseAppSettings.KEY_DROP_FILES_DRAG_MODE, "")))
    private val delayFlow = MutableStateFlow(snapDelay(store.getInt(BaseAppSettings.KEY_DROP_FILES_SHOW_DELAY_MS, 0)))
    private val closeWhenDragEnds = BooleanSetting(store, BaseAppSettings.KEY_DROP_FILES_CLOSE_WHEN_DRAG_ENDS, default = true)
    private val dragOutMove = BooleanSetting(store, BaseAppSettings.KEY_DROP_FILES_DRAG_OUT_MOVES, default = false)
    private val trayMenuFlow = MutableStateFlow(TrayMenuStyle.fromStorage(store.getString(BaseAppSettings.KEY_TRAY_MENU_STYLE, "")))

    val dragMode: StateFlow<DropFilesDragMode> = modeFlow.asStateFlow()
    val showDelayMs: StateFlow<Int> = delayFlow.asStateFlow()
    val closeWhenDragEndsElsewhere: StateFlow<Boolean> = closeWhenDragEnds.flow
    val dragOutMoves: StateFlow<Boolean> = dragOutMove.flow
    val trayMenuStyle: StateFlow<TrayMenuStyle> = trayMenuFlow.asStateFlow()

    fun setDragMode(value: DropFilesDragMode) {
        store.putString(BaseAppSettings.KEY_DROP_FILES_DRAG_MODE, value.storageKey)
        modeFlow.value = value
    }

    fun setShowDelayMs(value: Int) {
        val snapped = snapDelay(value)
        store.putInt(BaseAppSettings.KEY_DROP_FILES_SHOW_DELAY_MS, snapped)
        delayFlow.value = snapped
    }

    fun setCloseWhenDragEndsElsewhere(value: Boolean) = closeWhenDragEnds.set(value)

    fun setDragOutMoves(value: Boolean) = dragOutMove.set(value)

    fun setTrayMenuStyle(value: TrayMenuStyle) {
        store.putString(BaseAppSettings.KEY_TRAY_MENU_STYLE, value.storageKey)
        trayMenuFlow.value = value
    }

    fun forgetInMemory() {
        modeFlow.value = DropFilesDragMode.Off
        delayFlow.value = 0
        closeWhenDragEnds.forget()
        dragOutMove.forget()
        trayMenuFlow.value = TrayMenuStyle.Full
    }

    companion object {
        const val SHOW_DELAY_STEP_MS = 500
        const val SHOW_DELAY_MAX_MS = 3_000

        fun snapDelay(value: Int): Int =
            ((value.coerceIn(0, SHOW_DELAY_MAX_MS).toDouble() / SHOW_DELAY_STEP_MS).roundToInt() * SHOW_DELAY_STEP_MS)
    }
}
