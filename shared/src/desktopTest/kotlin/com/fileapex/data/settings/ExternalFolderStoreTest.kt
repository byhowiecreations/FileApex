package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalFolderStoreTest {
    private val kv = MapKvStore()

    @Test
    fun foldersKeepTheOrderTheyWereAddedInAndSurviveARestart() {
        val s = BaseAppSettings(kv)
        s.externalFolders.add(ExternalFolderEntry("Photos", "b1"))
        s.externalFolders.add(ExternalFolderEntry("Work\tdocs\n", "b2"))
        val expected = listOf(ExternalFolderEntry("Photos", "b1"), ExternalFolderEntry("Work\tdocs\n", "b2"))
        assertEquals(expected, s.externalFolders.folders.value)
        assertEquals(expected, BaseAppSettings(kv).externalFolders.folders.value)
    }

    @Test
    fun removingDropsOnlyThatBookmark() {
        val s = BaseAppSettings(kv)
        s.externalFolders.add(ExternalFolderEntry("A", "b1"))
        s.externalFolders.add(ExternalFolderEntry("B", "b2"))
        s.externalFolders.remove("b1")
        assertEquals(listOf(ExternalFolderEntry("B", "b2")), BaseAppSettings(kv).externalFolders.folders.value)
    }

    @Test
    fun aRefreshedBookmarkReplacesTheStaleOneInPlace() {
        val s = BaseAppSettings(kv)
        s.externalFolders.add(ExternalFolderEntry("A", "old"))
        s.externalFolders.add(ExternalFolderEntry("B", "b2"))
        s.externalFolders.replaceBookmark("old", "new")
        assertEquals(listOf(ExternalFolderEntry("A", "new"), ExternalFolderEntry("B", "b2")), s.externalFolders.folders.value)
    }

    @Test
    fun resetToDefaultsClearsThemInMemoryAndOnDisk() {
        val s = BaseAppSettings(kv)
        s.externalFolders.add(ExternalFolderEntry("A", "b1"))
        s.resetToDefaults()
        assertTrue(s.externalFolders.folders.value.isEmpty())
        assertTrue(BaseAppSettings(kv).externalFolders.folders.value.isEmpty())
    }

    @Test
    fun unreadableStoredTextGivesAnEmptyListNotACrash() {
        kv.putString(BaseAppSettings.KEY_EXTERNAL_FOLDERS, "not json")
        assertTrue(BaseAppSettings(kv).externalFolders.folders.value.isEmpty())
    }
}
