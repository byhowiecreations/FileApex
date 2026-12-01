package com.fileapex.ui.adaptive.simple

import com.fileapex.i18n.AppI18n
import com.fileapex.ui.adaptive.SimpleRailEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class SimpleBottomBarTabsTest {
    @Test
    fun theCompactBarCarriesHomeLocalSplitViewAndSettings() {
        assertEquals(
            listOf(SimpleRailEntry.Home, SimpleRailEntry.LocalFiles, SimpleRailEntry.Browse, SimpleRailEntry.Settings),
            SimpleBottomBarLayoutPolicy.tabs()
        )
    }

    @Test
    fun theBarTabsAreAllRailEntriesSoBothNavigationsAgree() {
        val rail = SimpleRailCatalog.primaryEntries()
        assertEquals(emptyList<SimpleRailEntry>(), SimpleBottomBarLayoutPolicy.tabs().filterNot { it in rail })
    }

    @Test
    fun theRailAndBottomBarUseHomeLocalFilesSplitViewAndSettingsLabels() {
        assertEquals("home", SimpleRailCatalog.labelKey(SimpleRailEntry.Home))
        assertEquals("local_files", SimpleRailCatalog.labelKey(SimpleRailEntry.LocalFiles))
        assertEquals("split_view_label", SimpleRailCatalog.labelKey(SimpleRailEntry.Browse))
        assertEquals("bulletin_board", SimpleRailCatalog.labelKey(SimpleRailEntry.BulletinBoard))
        assertEquals("settings", SimpleRailCatalog.labelKey(SimpleRailEntry.Settings))
        assertEquals("Home", AppI18n.t("home"))
        assertEquals("Local Files", AppI18n.t("local_files"))
        assertEquals("Split View", AppI18n.t("split_view_label"))
    }
}
