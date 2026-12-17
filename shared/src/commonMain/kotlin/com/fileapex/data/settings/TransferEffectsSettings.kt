package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ArrivalStyle {
    DropIn,
    LightField,
    WarpDissolve,
    OrbitalSlingshot,
    NotchIsland,
    NotchTuck,
    Minimal;

    companion object {
        fun fromStorage(raw: String): ArrivalStyle =
            entries.firstOrNull { it.name == raw } ?: NotchIsland
    }
}

enum class ArrivalEdge {
    TopNotch,
    RightEdge,
    LeftEdge;

    companion object {
        fun fromStorage(raw: String): ArrivalEdge =
            entries.firstOrNull { it.name == raw } ?: TopNotch
    }
}

class TransferEffectsSettings(private val store: SettingsKvStore) {
    private val flickToSendFlow = MutableStateFlow(store.getBoolean(KEY_FLICK_TO_SEND, true))
    val flickToSendEnabled: StateFlow<Boolean> = flickToSendFlow.asStateFlow()

    private val dragToTopFlow = MutableStateFlow(store.getBoolean(KEY_DRAG_TO_TOP, true))
    val dragToTopEnabled: StateFlow<Boolean> = dragToTopFlow.asStateFlow()

    private val arrivalAnimationFlow = MutableStateFlow(store.getBoolean(KEY_ARRIVAL_ANIMATION, true))
    val arrivalAnimationEnabled: StateFlow<Boolean> = arrivalAnimationFlow.asStateFlow()

    private val arrivalStyleFlow = MutableStateFlow(
        ArrivalStyle.fromStorage(store.getString(KEY_ARRIVAL_STYLE, ArrivalStyle.NotchIsland.name))
    )
    val arrivalStyle: StateFlow<ArrivalStyle> = arrivalStyleFlow.asStateFlow()

    private val arrivalEdgeFlow = MutableStateFlow(
        ArrivalEdge.fromStorage(store.getString(KEY_ARRIVAL_EDGE, ArrivalEdge.TopNotch.name))
    )
    val arrivalEdge: StateFlow<ArrivalEdge> = arrivalEdgeFlow.asStateFlow()

    private val arrivalSoundFlow = MutableStateFlow(store.getBoolean(KEY_ARRIVAL_SOUND, false))
    val arrivalSoundEnabled: StateFlow<Boolean> = arrivalSoundFlow.asStateFlow()

    private val hapticFeedbackFlow = MutableStateFlow(store.getBoolean(KEY_HAPTIC_FEEDBACK, true))
    val hapticFeedbackEnabled: StateFlow<Boolean> = hapticFeedbackFlow.asStateFlow()

    fun setFlickToSendEnabled(enabled: Boolean) {
        flickToSendFlow.value = enabled
        store.putBoolean(KEY_FLICK_TO_SEND, enabled)
    }

    fun setDragToTopEnabled(enabled: Boolean) {
        dragToTopFlow.value = enabled
        store.putBoolean(KEY_DRAG_TO_TOP, enabled)
    }

    fun setArrivalAnimationEnabled(enabled: Boolean) {
        arrivalAnimationFlow.value = enabled
        store.putBoolean(KEY_ARRIVAL_ANIMATION, enabled)
    }

    fun setArrivalStyle(style: ArrivalStyle) {
        arrivalStyleFlow.value = style
        store.putString(KEY_ARRIVAL_STYLE, style.name)
    }

    fun setArrivalEdge(edge: ArrivalEdge) {
        arrivalEdgeFlow.value = edge
        store.putString(KEY_ARRIVAL_EDGE, edge.name)
    }

    fun setArrivalSoundEnabled(enabled: Boolean) {
        arrivalSoundFlow.value = enabled
        store.putBoolean(KEY_ARRIVAL_SOUND, enabled)
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        hapticFeedbackFlow.value = enabled
        store.putBoolean(KEY_HAPTIC_FEEDBACK, enabled)
    }

    private companion object {
        const val KEY_FLICK_TO_SEND = "transfer_effects_flick_to_send"
        const val KEY_DRAG_TO_TOP = "transfer_effects_drag_to_top"
        const val KEY_ARRIVAL_ANIMATION = "transfer_effects_arrival_animation"
        const val KEY_ARRIVAL_STYLE = "transfer_effects_arrival_style"
        const val KEY_ARRIVAL_EDGE = "transfer_effects_arrival_edge"
        const val KEY_ARRIVAL_SOUND = "transfer_effects_arrival_sound"
        const val KEY_HAPTIC_FEEDBACK = "transfer_effects_haptic_feedback"
    }
}
