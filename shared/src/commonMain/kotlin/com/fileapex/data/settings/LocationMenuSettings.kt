package com.fileapex.data.settings

import com.fileapex.domain.browse.LocationMenuConfig
import com.fileapex.domain.browse.LocationView
import com.fileapex.domain.browse.TrailMode
import com.fileapex.domain.browse.UsualFolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the location menu shows. With the override off each file view keeps its own choices;
 * with it on every view reads and writes one shared set. The menu's gear and the Settings page edit this same store.
 */
class LocationMenuSettings(private val store: SettingsKvStore) {
    private val override = MutableStateFlow(store.getBoolean(KEY_OVERRIDE, false))
    private val version = MutableStateFlow(0L)

    val overrideOn: StateFlow<Boolean> = override.asStateFlow()

    /** Bumped on every change so an open menu or page re-reads the settings. */
    val changes: StateFlow<Long> = version.asStateFlow()

    fun config(view: LocationView, deviceIsPhone: Boolean): LocationMenuConfig {
        val tag = tagOf(view)
        return LocationMenuConfig(
            hiddenFolders = UsualFolder.entries.filterNot { isVisible(tag, it, deviceIsPhone) }.toSet(),
            hiddenFavorites = hiddenFavorites(),
            mode = trailMode()
        )
    }

    fun isVisible(view: LocationView, folder: UsualFolder, deviceIsPhone: Boolean): Boolean =
        isVisible(tagOf(view), folder, deviceIsPhone)

    fun setVisible(view: LocationView, folder: UsualFolder, visible: Boolean) {
        store.putBoolean(folderKey(tagOf(view), folder), visible)
        version.value++
    }

    /** One choice for every view: a favorite the user turned off stays out of the menu. */
    fun setFavoriteShown(path: String, shown: Boolean) {
        val hidden = hiddenFavorites()
        store.putString(KEY_HIDDEN_FAVORITES, (if (shown) hidden - path else hidden + path).joinToString("\n"))
        version.value++
    }

    private fun hiddenFavorites(): Set<String> = store.getString(KEY_HIDDEN_FAVORITES, "").split('\n').filter { it.isNotBlank() }.toSet()

    fun setOverride(on: Boolean) {
        store.putBoolean(KEY_OVERRIDE, on)
        override.value = on
        version.value++
    }

    fun trailMode(): TrailMode =
        TrailMode.entries.firstOrNull { it.name == store.getString(KEY_TRAIL, TrailMode.Breadcrumb.name) } ?: TrailMode.Breadcrumb

    fun setTrailMode(mode: TrailMode) {
        store.putString(KEY_TRAIL, mode.name)
        version.value++
    }

    fun forgetInMemory() {
        override.value = false
        version.value++
    }

    private fun tagOf(view: LocationView): String = if (override.value) SHARED else view.name

    private fun isVisible(tag: String, folder: UsualFolder, deviceIsPhone: Boolean): Boolean =
        store.getBoolean(folderKey(tag, folder), folder != UsualFolder.Screenshots || deviceIsPhone)

    private fun folderKey(tag: String, folder: UsualFolder) = "$PREFIX${tag}_${folder.name}"

    private companion object {
        const val PREFIX = "location_menu_"
        const val SHARED = "shared"
        const val KEY_OVERRIDE = "location_menu_override"
        const val KEY_TRAIL = "location_menu_trail"
        const val KEY_HIDDEN_FAVORITES = "location_menu_hidden_favorites"
    }
}
