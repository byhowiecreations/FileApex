package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App cache identifiers (Android package names or desktop cache paths) pinned to skip bulk clearing. */
class AppCacheExclusionsStore(private val store: SettingsKvStore) {
    private val state = MutableStateFlow(
        store.getString(KEY, "").split('\n').filter { it.isNotBlank() }.toSet()
    )
    val excluded: StateFlow<Set<String>> = state.asStateFlow()

    fun toggle(id: String) {
        val current = state.value
        val next = if (id in current) current - id else current + id
        state.value = next
        store.putString(KEY, next.joinToString("\n"))
    }

    fun forgetInMemory() {
        state.value = emptySet()
    }

    private companion object {
        const val KEY = BaseAppSettings.KEY_APP_CACHE_EXCLUSIONS
    }
}
