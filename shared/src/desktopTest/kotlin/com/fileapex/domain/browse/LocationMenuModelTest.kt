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

    @Test fun aSandboxedRootShowsUnderItsFolderNameNotItsContainerPath() {
        val root = "/var/mobile/Containers/Data/Application/5F3E/Documents"
        assertEquals("FileApex", LocationMenuModel.displayPath(root, root, "FileApex"))
        assertEquals("FileApex/Photos/2026", LocationMenuModel.displayPath("$root/Photos/2026", root, "FileApex"))
    }

    @Test fun pathsOutsideTheSandboxedRootAndOtherPlatformsStayAsTheyAre() {
        val root = "/var/mobile/Containers/Data/Application/5F3E/Documents"
        assertEquals("/private/var/mobile/Other", LocationMenuModel.displayPath("/private/var/mobile/Other", root, "FileApex"))
        assertEquals("$root/Photos", LocationMenuModel.displayPath("$root/Photos", root, null))
        assertEquals("/Users/cliff/src", LocationMenuModel.displayPath("/Users/cliff/src", "/Users/cliff", null))
    }

    @Test fun theDriveNamesOfAPairedSandboxedDeviceAreReadOnlyOutsideItsTopFolder() {
        val root = "/var/mobile/Containers/Data/Application/5F3E/Documents"
        val library = "/var/mobile/Containers/Data/Application/5F3E/Library/Caches/PhotosLibrary"
        assertTrue(LocationMenuModel.needsDriveNames("$library/Photos", root, "FileApex"))
        assertEquals(false, LocationMenuModel.needsDriveNames("$root/Trips", root, "FileApex"))
        assertEquals(false, LocationMenuModel.needsDriveNames("/Volumes/USB", "/Users/cliff", null))
    }

    @Test fun aSiblingFolderWithTheRootNameAsPrefixIsNotInsideTheRoot() {
        val root = "/var/mobile/Containers/Data/Application/5F3E/Documents"
        assertEquals("$root-old/a", LocationMenuModel.displayPath("$root-old/a", root, "FileApex"))
    }

    @Test fun aGrantedFolderOutsideTheRootShowsUnderItsOwnName() {
        val root = "/var/mobile/Containers/Data/Application/5F3E/Documents"
        val blip = BrowsePlace("Blip", "/var/mobile/Containers/Data/Application/9A11/Documents", isDrive = true)
        val nested = BrowsePlace("Shots", "/var/mobile/Containers/Data/Application/9A11/Documents/Shots", isDrive = true)
        assertEquals("Blip", LocationMenuModel.displayPath(blip.path, root, "FileApex", listOf(blip)))
        assertEquals("Blip/a/b", LocationMenuModel.displayPath("${blip.path}/a/b", root, "FileApex", listOf(blip)))
        assertEquals("Shots/x", LocationMenuModel.displayPath("${nested.path}/x", root, "FileApex", listOf(blip, nested)))
    }

    private val app = "/app/Documents"
    private val library = "/app/Library/Caches/PhotosLibrary"
    private val iphonePlaces = listOf(BrowsePlace("Media", library, isDrive = true), BrowsePlace("USB", "/usb", isDrive = true))

    private fun iphoneMenu(current: String, recents: List<String> = emptyList(), mode: TrailMode = TrailMode.Breadcrumb) = LocationMenuModel.build(
        iphonePlaces, emptyList(), recents, current, app, iphonePlaces.map { it.path },
        LocationMenuConfig(emptySet(), emptySet(), mode), albumsAtRoot = library, rootListed = true
    )

    @Test
    fun anAlbumIsNamedAsPartOfTheAppFolderAndOtherDrivesKeepTheirName() {
        val roots = LocationMenuModel.namedRoots(iphonePlaces, albumsAtRoot = library, rootLabel = "FileApex")
        assertEquals("FileApex/Videos", LocationMenuModel.displayPath("$library/Videos", app, "FileApex", roots))
        assertEquals("USB/a", LocationMenuModel.displayPath("/usb/a", app, "FileApex", roots))
        assertEquals(iphonePlaces, LocationMenuModel.namedRoots(iphonePlaces, albumsAtRoot = library, rootLabel = null))
    }

    @Test
    fun albumsListedAtTheTopNeedNoEntryOfTheirOwn() {
        assertEquals(listOf("USB"), iphoneMenu(app).drives.map { it.label })
        assertEquals(emptyList<String>(), iphoneMenu(app, recents = listOf(library), mode = TrailMode.Recent).trail.map { it.path })
    }

    @Test
    fun theWayBackFromAnAlbumIsTheRootWhichTheMenuAlreadyLists() {
        assertEquals(emptyList<String>(), iphoneMenu("$library/Photos").trail.map { it.path })
        assertEquals(listOf("$app/Work"), iphoneMenu("$app/Work/2026").trail.map { it.path })
        assertEquals(listOf("/usb"), iphoneMenu("/usb/Clips").trail.map { it.path })
    }
}
