package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerFavoritesSettingTest {
    private val kv = MapKvStore()

    @Test
    fun togglingAddsThenRemovesAndKeepsTheOrderOfAddition() {
        val s = BaseAppSettings(kv)
        s.explorerFavoritesStore.toggle("/a")
        s.explorerFavoritesStore.toggle("/b")
        s.explorerFavoritesStore.toggle("/c")
        s.explorerFavoritesStore.toggle("/b")
        assertEquals(listOf("/a", "/c"), s.explorerFavoritesStore.favorites.value)
    }

    @Test
    fun favoritesSurviveARestartAndResetToDefaultsClearsThem() {
        val s = BaseAppSettings(kv)
        s.explorerFavoritesStore.toggle("/a")
        assertEquals(listOf("/a"), BaseAppSettings(kv).explorerFavoritesStore.favorites.value)
        s.resetToDefaults()
        assertTrue(s.explorerFavoritesStore.favorites.value.isEmpty())
        assertTrue(BaseAppSettings(kv).explorerFavoritesStore.favorites.value.isEmpty())
    }
}
