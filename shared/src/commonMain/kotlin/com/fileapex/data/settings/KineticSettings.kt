package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The home carousel: style, sphere options and dragged node positions. */
class KineticSettings(private val store: SettingsKvStore) {
    private val kineticPositions = DevicePositionTable(
        store, "kno:", listOf(BaseAppSettings.KEY_KINETIC_NODE_OFFSETS), listOf(BaseAppSettings.KEY_KINETIC_NODE_OFFSETS)
    )

    private val kineticStyleFlow = MutableStateFlow(
        KineticStyle.fromStorage(store.getString(BaseAppSettings.KEY_KINETIC_STYLE, KineticStyle.DEFAULT.name))
    )

    val style: StateFlow<KineticStyle> = kineticStyleFlow.asStateFlow()

    fun setStyle(style: KineticStyle) {
        store.putString(BaseAppSettings.KEY_KINETIC_STYLE, style.name)
        kineticStyleFlow.value = style
    }

    private val kineticSphereCleanModeFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_CLEAN_MODE, false)
    )

    private val kineticSphereConnectedLinesFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_CONNECTED_LINES, !store.getBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_CLEAN_MODE, false))
    )

    private val kineticSphereOrbitalRingsFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_ORBITAL_RINGS, !store.getBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_CLEAN_MODE, false))
    )

    private val kineticSpherePersistentWallpaperFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_PERSISTENT_WALLPAPER, false)
    )

    private val positionGuidesFlow = MutableStateFlow(
        store.getBoolean(BaseAppSettings.KEY_KINETIC_POSITION_GUIDES, false)
    )

    val positionGuidesEnabled: StateFlow<Boolean> = positionGuidesFlow.asStateFlow()

    fun setPositionGuidesEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_KINETIC_POSITION_GUIDES, enabled)
        positionGuidesFlow.value = enabled
    }

    val sphereCleanMode: StateFlow<Boolean> = kineticSphereCleanModeFlow.asStateFlow()

    val sphereConnectedLinesEnabled: StateFlow<Boolean> = kineticSphereConnectedLinesFlow.asStateFlow()

    val sphereOrbitalRingsEnabled: StateFlow<Boolean> = kineticSphereOrbitalRingsFlow.asStateFlow()

    val spherePersistentWallpaperEnabled: StateFlow<Boolean> = kineticSpherePersistentWallpaperFlow.asStateFlow()

    val nodeOffsets: StateFlow<Map<String, Pair<Float, Float>>> =
        kineticPositions.flow

    fun setSphereCleanMode(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_CLEAN_MODE, enabled)
        kineticSphereCleanModeFlow.value = enabled
        if (enabled) {
            setSphereConnectedLinesEnabled(false)
            setSphereOrbitalRingsEnabled(false)
        } else {
            setSphereConnectedLinesEnabled(true)
            setSphereOrbitalRingsEnabled(true)
        }
    }

    fun setSphereConnectedLinesEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_CONNECTED_LINES, enabled)
        kineticSphereConnectedLinesFlow.value = enabled
    }

    fun setSphereOrbitalRingsEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_ORBITAL_RINGS, enabled)
        kineticSphereOrbitalRingsFlow.value = enabled
    }

    fun setSpherePersistentWallpaperEnabled(enabled: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_KINETIC_SPHERE_PERSISTENT_WALLPAPER, enabled)
        kineticSpherePersistentWallpaperFlow.value = enabled
    }

    fun setNodeOffset(deviceId: String, dx: Float, dy: Float, persist: Boolean = true) {
        kineticPositions.put(mapOf(deviceId to Pair(dx, dy)), persist)
    }

    fun setNodeOffsets(offsets: Map<String, Pair<Float, Float>>, persist: Boolean = true) {
        kineticPositions.put(offsets, persist)
    }

    fun resetNodeOffsets() {
        kineticPositions.reset()
    }

    fun forgetInMemory() {
        kineticPositions.forgetInMemory()
        kineticStyleFlow.value = KineticStyle.DEFAULT
        kineticSphereCleanModeFlow.value = false
        kineticSphereConnectedLinesFlow.value = true
        kineticSphereOrbitalRingsFlow.value = true
        kineticSpherePersistentWallpaperFlow.value = false
        positionGuidesFlow.value = false
    }
}
