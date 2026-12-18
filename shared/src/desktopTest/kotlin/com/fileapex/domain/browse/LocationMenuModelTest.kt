package com.fileapex.domain.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationMenuModelTest {
    private val drive = BrowsePlace("D: (Data)", "D:", isDrive = true)
    private val desktop = BrowsePlace("Desktop", "/Users/cliff/Desktop", isDrive = false)
    private val downloads = BrowsePlace("Downloads", "/Users/cliff/Downloads", isDrive = false)
    private val screenshots = BrowsePlace("Screenshots", "/Users/cliff/Screenshots", isDrive = false)
    private val movies = BrowsePlace("Movies", "/Users/cliff/Movies", isDrive = false)
    private val places = listOf(drive, desktop, downloads, screenshots, movies)
    private val all = LocationMenuConfig(hiddenFolders = emptySet(), hiddenFavorites = emptySet(), mode = TrailMode.Breadcrumb)

    private fun build(
        config: LocationMenuConfig = all,
        favorites: List<String> = emptyList(),
        recents: List<String> = emptyList(),
        current: String = "/Users/cliff/Projects/app/src"
    ) = LocationMenuModel.build(places, favorites, recents, current, "/Users/cliff", listOf("D:"), config)

    @Test fun drivesAndFoldersAreSeparateSections() {
        val menu = build()
        assertEquals(listOf(drive), menu.drives)
        assertEquals(listOf(desktop, downloads, screenshots, movies), menu.folders)
    }

    @Test fun aHiddenUsualFolderLeavesTheMenuButDrivesStay() {
        val menu = build(all.copy(hiddenFolders = setOf(UsualFolder.Screenshots, UsualFolder.Desktop)))
        assertEquals(listOf(downloads, movies), menu.folders)
        assertEquals(listOf(drive), menu.drives)
    }

    @Test fun moviesCountsAsVideos() {
        assertEquals(UsualFolder.Videos, UsualFolder.of(movies))
        assertEquals(UsualFolder.Downloads, UsualFolder.of(BrowsePlace("Download", "/sdcard/Download", false)))
        assertEquals(null, UsualFolder.of(BrowsePlace("Projects", "/x/Projects", false)))
        val menu = build(all.copy(hiddenFolders = setOf(UsualFolder.Videos)))
        assertTrue(movies !in menu.folders)
    }

    @Test fun favoritesAreCappedAtEight() {
        val many = (1..11).map { "/Users/cliff/fav$it" }
        assertEquals(many.take(8), build(favorites = many).favorites.map { it.path })
    }

    @Test fun aFavoriteTheUserTurnedOffLeavesTheMenuAndTheNextOneTakesItsPlace() {
        val many = (1..9).map { "/Users/cliff/fav$it" }
        val menu = build(all.copy(hiddenFavorites = setOf("/Users/cliff/fav2")), favorites = many)
        assertEquals(listOf(1, 3, 4, 5, 6, 7, 8, 9).map { "/Users/cliff/fav$it" }, menu.favorites.map { it.path })
    }

    @Test fun breadcrumbListsParentsNearestFirstWithoutTheCurrentFolder() {
        val menu = build(current = "/Users/cliff/Projects/app/src")
        assertEquals(
            listOf("/Users/cliff/Projects/app", "/Users/cliff/Projects", "/Users/cliff"),
            menu.trail.map { it.path }
        )
        assertEquals(listOf("app", "Projects", "cliff"), menu.trail.map { it.label })
    }

    @Test fun breadcrumbInsideADriveStopsAtTheDriveRoot() {
        val menu = LocationMenuModel.build(places, emptyList(), emptyList(), "D:/Projects/RoughPatch", "/Users/cliff", listOf("D:"), all)
        assertEquals(listOf("D:/Projects", "D:"), menu.trail.map { it.path })
    }

    @Test fun recentlyVisitedUsesTheGivenOrderWithoutTheCurrentFolderOrDuplicates() {
        val recents = listOf("/a", "/Users/cliff/Projects/app/src", "/b", "/a", "/c")
        val menu = build(all.copy(mode = TrailMode.Recent), recents = recents)
        assertEquals(listOf("/a", "/b", "/c"), menu.trail.map { it.path })
    }

    @Test fun recentlyVisitedIsCappedAtEight() {
        val recents = (1..12).map { "/r$it" }
        assertEquals(8, build(all.copy(mode = TrailMode.Recent), recents = recents).trail.size)
    }

    @Test fun atTheTopOfTheDeviceThereIsNoTrail() {
        assertTrue(build(current = "/Users/cliff").trail.isEmpty())
    }

    @Test fun onlyAndroidIsAPhonePlatform() {
        assertTrue(LocationMenuModel.isPhonePlatform("Android"))
        assertTrue(LocationMenuModel.isPhonePlatform(" android "))
        assertTrue(!LocationMenuModel.isPhonePlatform("macOS"))
        assertTrue(!LocationMenuModel.isPhonePlatform(""))
    }
}
