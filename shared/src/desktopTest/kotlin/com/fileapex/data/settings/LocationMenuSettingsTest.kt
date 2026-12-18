package com.fileapex.data.settings

import com.fileapex.domain.browse.LocationView
import com.fileapex.domain.browse.TrailMode
import com.fileapex.domain.browse.UsualFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationMenuSettingsTest {
    private class MemoryKvStore : SettingsKvStore {
        val data = mutableMapOf<String, Any>()
        override fun contains(key: String): Boolean = key in data
        override fun getBoolean(key: String, default: Boolean): Boolean = (data[key] as? Boolean) ?: default
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun getString(key: String, default: String): String = (data[key] as? String) ?: default
        override fun putString(key: String, value: String) { data[key] = value }
        override fun getInt(key: String, default: Int): Int = (data[key] as? Int) ?: default
        override fun putInt(key: String, value: Int) { data[key] = value }
        override fun getLong(key: String, default: Long): Long = (data[key] as? Long) ?: default
        override fun putLong(key: String, value: Long) { data[key] = value }
        override fun keys(prefix: String): List<String> = data.keys.filter { it.startsWith(prefix) }
        override fun remove(key: String) { data.remove(key) }
        override fun clear() { data.clear() }
    }

    private val kv = MemoryKvStore()
    private val settings = LocationMenuSettings(kv)

    private fun hidden(view: LocationView, phone: Boolean) = settings.config(view, phone).hiddenFolders

    @Test fun screenshotsShowOnlyForPhonesUntilTheUserChoosesOtherwise() {
        assertEquals(setOf(UsualFolder.Screenshots), hidden(LocationView.LocalFiles, phone = false))
        assertEquals(emptySet<UsualFolder>(), hidden(LocationView.Remote, phone = true))
    }

    @Test fun eachViewKeepsItsOwnChoiceWhileOverrideIsOff() {
        settings.setVisible(LocationView.LocalFiles, UsualFolder.Music, false)
        assertTrue(UsualFolder.Music in hidden(LocationView.LocalFiles, phone = false))
        assertFalse(UsualFolder.Music in hidden(LocationView.Remote, phone = false))
        assertFalse(UsualFolder.Music in hidden(LocationView.SplitView, phone = false))
    }

    @Test fun overrideMakesEveryViewFollowOneSharedSet() {
        settings.setOverride(true)
        settings.setVisible(LocationView.Remote, UsualFolder.Music, false)
        listOf(LocationView.LocalFiles, LocationView.Remote, LocationView.SplitView).forEach {
            assertTrue(UsualFolder.Music in hidden(it, phone = false))
        }
    }

    @Test fun turningOverrideOffReturnsToEachViewsOwnChoices() {
        settings.setVisible(LocationView.LocalFiles, UsualFolder.Music, false)
        settings.setOverride(true)
        settings.setVisible(LocationView.LocalFiles, UsualFolder.Videos, false)
        settings.setOverride(false)
        assertTrue(UsualFolder.Music in hidden(LocationView.LocalFiles, phone = false))
        assertFalse(UsualFolder.Videos in hidden(LocationView.LocalFiles, phone = false))
    }

    @Test fun trailModeIsSavedAndBreadcrumbIsTheDefault() {
        assertEquals(TrailMode.Breadcrumb, settings.config(LocationView.Remote, false).mode)
        settings.setTrailMode(TrailMode.Recent)
        assertEquals(TrailMode.Recent, settings.config(LocationView.LocalFiles, false).mode)
    }

    @Test fun everyFavoriteShowsUntilTheUserTurnsItOffAndItIsOneChoiceForAllViews() {
        assertTrue(settings.config(LocationView.LocalFiles, false).hiddenFavorites.isEmpty())
        settings.setFavoriteShown("/a", false)
        settings.setFavoriteShown("/b", false)
        settings.setFavoriteShown("/b", true)
        listOf(LocationView.LocalFiles, LocationView.Remote, LocationView.SplitView).forEach {
            assertEquals(setOf("/a"), settings.config(it, false).hiddenFavorites)
        }
    }

    @Test fun aSecondStoreOnTheSameValuesReadsTheSameChoices() {
        settings.setVisible(LocationView.Remote, UsualFolder.Pictures, false)
        settings.setTrailMode(TrailMode.Recent)
        settings.setFavoriteShown("/a", false)
        val reopened = LocationMenuSettings(kv)
        assertTrue(UsualFolder.Pictures in reopened.config(LocationView.Remote, false).hiddenFolders)
        assertEquals(TrailMode.Recent, reopened.config(LocationView.Remote, false).mode)
        assertEquals(setOf("/a"), reopened.config(LocationView.Remote, false).hiddenFavorites)
    }

    @Test fun changesBumpTheVersionSoOpenMenusRefresh() {
        val before = settings.changes.value
        settings.setOverride(true)
        assertTrue(settings.changes.value > before)
    }
}
