package com.fileapex.presentation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalExplorerNavigationTest {
    @After fun reset() {
        LocalExplorerNavigation.request.value?.let(LocalExplorerNavigation::clear)
    }

    @Test fun openingTheFileScreenKeepsItsCurrentFolder() {
        LocalExplorerNavigation.showFiles()
        assertEquals(LocalExplorerNavigation.Request.Files, LocalExplorerNavigation.request.value)
    }

    @Test fun showingAFileOpensItsFolder() {
        LocalExplorerNavigation.showFile("/data/Download/a.txt")
        assertEquals(LocalExplorerNavigation.Request.Folder("/data/Download"), LocalExplorerNavigation.request.value)
        LocalExplorerNavigation.showFolder("/data/Pictures/")
        assertEquals(LocalExplorerNavigation.Request.Folder("/data/Pictures"), LocalExplorerNavigation.request.value)
    }

    @Test fun clearingAnOlderRequestKeepsTheNewerOne() {
        LocalExplorerNavigation.showFolder("/a")
        val older = LocalExplorerNavigation.request.value!!
        LocalExplorerNavigation.showFiles()
        LocalExplorerNavigation.clear(older)
        assertEquals(LocalExplorerNavigation.Request.Files, LocalExplorerNavigation.request.value)
        LocalExplorerNavigation.clear(LocalExplorerNavigation.Request.Files)
        assertNull(LocalExplorerNavigation.request.value)
    }
}
