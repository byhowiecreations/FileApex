package com.fileapex.data.files

import com.fileapex.data.settings.ExplorerSort
import com.fileapex.data.settings.ExplorerSortMode
import com.fileapex.data.settings.BaseAppSettings
import com.fileapex.notice.MapKvStore
import com.fileapex.presentation.LocalRecursiveSearch
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hidden entries stay out of listings unless the user turns on Show hidden files for their own explorer.
 * Listings served to peers never include them.
 */
class ShowHiddenFilesTest {
    private val root: File = Files.createTempDirectory("show-hidden").toFile().also { dir ->
        File(dir, ".config").mkdirs()
        File(dir, ".config/report.txt").writeText("x")
        File(dir, ".env").writeText("x")
        File(dir, "Docs").mkdirs()
        File(dir, "report.md").writeText("x")
    }

    @After fun cleanUp() {
        root.deleteRecursively()
    }

    private fun names(listing: DirectoryListing) = (listing.directories + listing.files).map { it.name }

    @Test fun aListingLeavesHiddenEntriesOutByDefault() {
        val listing = LocalFileRepository().listDirectory(root.absolutePath).getOrThrow()
        assertEquals(listOf("Docs", "report.md"), names(listing))
    }

    @Test fun showingHiddenEntriesListsThemWithTheRest() {
        val listing = LocalFileRepository().listDirectory(root.absolutePath, includeHidden = true).getOrThrow()
        assertEquals(listOf(".config", "Docs", ".env", "report.md"), names(listing))
    }

    @Test fun theCacheKeepsTheTwoListingsApart() {
        val repository = LocalFileRepository()
        assertFalse(".env" in names(repository.listDirectory(root.absolutePath).getOrThrow()))
        assertTrue(".env" in names(repository.listDirectory(root.absolutePath, includeHidden = true).getOrThrow()))
        assertFalse(".env" in names(repository.listDirectory(root.absolutePath).getOrThrow()))
    }

    @Test fun subfolderSearchLooksInsideHiddenFoldersOnlyWhenShown() {
        val hiddenOff = LocalRecursiveSearch.search(root.absolutePath, "report", ExplorerSortMode.Name)
        assertEquals(listOf("report.md"), hiddenOff.files.map { it.name })
        val hiddenOn = LocalRecursiveSearch.search(root.absolutePath, "report", ExplorerSortMode.Name, includeHidden = true)
        assertEquals(listOf("report.md", "report.txt"), hiddenOn.files.map { it.name })
    }

    @Test fun aDotNameOrTheWindowsHiddenFlagHidesAnEntry() {
        assertTrue(isHiddenEntry(".git", dosHidden = false))
        assertTrue(isHiddenEntry("desktop.ini", dosHidden = true))
        assertFalse(isHiddenEntry("Documents", dosHidden = false))
    }

    @Test fun theSettingIsOffUntilTurnedOnAndIsRemembered() {
        val store = MapKvStore()
        val settings = BaseAppSettings(store)
        assertFalse(settings.explorer.showHidden.value)
        settings.explorer.setShowHidden(true)
        assertTrue(settings.explorer.showHidden.value)
        assertTrue(BaseAppSettings(store).explorer.showHidden.value)
    }

    @Test fun theSortChoiceIsRemembered() {
        val store = MapKvStore()
        val settings = BaseAppSettings(store)
        assertEquals(ExplorerSort(), settings.explorer.sort.value)
        val bySizeSmallestFirst = ExplorerSort(ExplorerSortMode.Size, reversed = true)
        settings.explorer.setSort(bySizeSmallestFirst)
        assertEquals(bySizeSmallestFirst, BaseAppSettings(store).explorer.sort.value)
    }
}
