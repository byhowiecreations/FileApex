package com.fileapex.ui.explorer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the selection bar offers: Delete once something is ticked, invert only on desktop, the count as its title. */
class ExplorerSelectionBarPolicyTest {
    @Test fun deleteShowsOnceSomethingIsTickedOnLocalAndRemoteDevices() {
        assertTrue(ExplorerSelectionBarPolicy.showDelete(selectedCount = 1, isPicker = false, isDemo = false))
        assertFalse(ExplorerSelectionBarPolicy.showDelete(selectedCount = 0, isPicker = false, isDemo = false))
    }

    @Test fun aFilePickerAndTheDemoNeverOfferDelete() {
        assertFalse(ExplorerSelectionBarPolicy.showDelete(selectedCount = 3, isPicker = true, isDemo = false))
        assertFalse(ExplorerSelectionBarPolicy.showDelete(selectedCount = 3, isPicker = false, isDemo = true))
    }

    @Test fun invertIsADesktopCommand() {
        assertTrue(ExplorerSelectionBarPolicy.showInvert(isDesktop = true))
        assertFalse(ExplorerSelectionBarPolicy.showInvert(isDesktop = false))
    }

    @Test fun theTitleCountsTheTickedItems() {
        assertEquals("0 selected", ExplorerSelectionBarPolicy.title(0))
        assertEquals("1 selected", ExplorerSelectionBarPolicy.title(1))
        assertEquals("12 selected", ExplorerSelectionBarPolicy.title(12))
    }

    private val apk = com.fileapex.domain.model.RemoteFileItem("tool.apk", "/d/tool.apk", 10, 0, false, "application/vnd.android.package-archive")
    private val txt = com.fileapex.domain.model.RemoteFileItem("a.txt", "/d/a.txt", 10, 0, false, "text/plain")

    @Test fun installAppliesToExactlyOneTickedLocalPackageOnAndroid() {
        val shown = listOf(apk, txt)
        assertEquals(apk, ExplorerSelectionBarPolicy.installable(setOf(apk.id), shown, isLocal = true, isAndroid = true, managedByStore = false))
        assertEquals(null, ExplorerSelectionBarPolicy.installable(setOf(apk.id, txt.id), shown, isLocal = true, isAndroid = true, managedByStore = false))
        assertEquals(null, ExplorerSelectionBarPolicy.installable(setOf(txt.id), shown, isLocal = true, isAndroid = true, managedByStore = false))
        assertEquals(null, ExplorerSelectionBarPolicy.installable(setOf(apk.id), shown, isLocal = true, isAndroid = false, managedByStore = false))
        assertEquals(null, ExplorerSelectionBarPolicy.installable(setOf(apk.id), shown, isLocal = true, isAndroid = true, managedByStore = true))
    }

    @Test fun cutIsOfferedOnAnotherDeviceOnceSomethingIsTicked() {
        assertTrue(ExplorerSelectionBarPolicy.showCut(selectedCount = 1, isRemote = true, isPicker = false))
        assertFalse(ExplorerSelectionBarPolicy.showCut(selectedCount = 0, isRemote = true, isPicker = false))
    }

    @Test fun cutIsNotOfferedForPicturesOfAnotherIphone() {
        assertFalse(ExplorerSelectionBarPolicy.showCut(selectedCount = 1, isRemote = true, isPicker = false, readOnly = true))
    }

    @Test fun cutIsNotOfferedOnThisDeviceWhereMoveToAFolderExistsOrInAPicker() {
        assertFalse(ExplorerSelectionBarPolicy.showCut(selectedCount = 2, isRemote = false, isPicker = false))
        assertFalse(ExplorerSelectionBarPolicy.showCut(selectedCount = 2, isRemote = true, isPicker = true))
    }
}
