package com.fileapex.navigation

import com.fileapex.presentation.BrowseTarget
import com.fileapex.ui.HomeTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The phone and wide layouts name the page they show differently; what was typed on it is kept only while both mean the same one. */
class ShownPageTest {
    private val local = AppRoute.Explorer(BrowseTarget.Local("me", "This device", "/"))
    private val peer = BrowseTarget.Remote("peer", "Laptop", "localhost", 1, "/")

    @Test
    fun foldingKeepsThePage() {
        assertEquals(ShownPage.wide(HomeTab.Devices, null), ShownPage.phone(AppRoute.Devices))
        assertEquals(ShownPage.wide(HomeTab.Devices, peer), ShownPage.phone(AppRoute.Explorer(peer)))
        assertEquals(ShownPage.wide(HomeTab.Files, local.target), ShownPage.phone(local))
        assertEquals(ShownPage.wide(HomeTab.Files, null), ShownPage.phone(local))
        assertEquals(ShownPage.wide(HomeTab.Settings, null), ShownPage.phone(AppRoute.Settings))
    }

    @Test
    fun theOpenDeviceBehindSettingsOrFilesDoesNotCount() {
        assertEquals(ShownPage.wide(HomeTab.Settings, peer), ShownPage.phone(AppRoute.Settings))
        assertEquals(ShownPage.wide(HomeTab.Files, peer), ShownPage.phone(local))
    }

    @Test
    fun anotherPageStartsFresh() {
        assertNotEquals(ShownPage.phone(AppRoute.Devices), ShownPage.phone(AppRoute.Settings))
        assertNotEquals(ShownPage.phone(AppRoute.Explorer(peer)), ShownPage.phone(AppRoute.Devices))
    }
}
