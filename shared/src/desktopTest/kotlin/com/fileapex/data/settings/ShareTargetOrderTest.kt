package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareTargetOrderTest {
    private val ranked = listOf("a", "b", "c", "d")

    @Test
    fun automaticKeepsTheRankedOrder() {
        assertEquals(ranked, ShareTargetOrder.arrange(null, ranked) { it })
    }

    @Test
    fun aChosenOrderShowsOnlyTheChosenDevicesInThatOrder() {
        assertEquals(listOf("c", "a"), ShareTargetOrder.arrange(listOf("c", "a"), ranked) { it })
    }

    @Test
    fun devicesRemovedFromTheRosterAreDroppedFromTheChosenOrder() {
        assertEquals(listOf("b"), ShareTargetOrder.arrange(listOf("gone", "b"), ranked) { it })
        assertEquals(emptyList<String>(), ShareTargetOrder.arrange(emptyList(), ranked) { it })
    }

    @Test
    fun moveToPutsADeviceAtTheNewPlaceAndIgnoresPlacesOutsideTheList() {
        val order = listOf("a", "b", "c")
        assertEquals(listOf("c", "a", "b"), ShareTargetOrder.moveTo(order, 2, 0))
        assertEquals(listOf("b", "c", "a"), ShareTargetOrder.moveTo(order, 0, 2))
        assertEquals(order, ShareTargetOrder.moveTo(order, 1, 1))
        assertEquals(order, ShareTargetOrder.moveTo(order, -1, 1))
        assertEquals(order, ShareTargetOrder.moveTo(order, 0, 9))
    }

    @Test
    fun includeAppendsOnceAndExcludeRemoves() {
        assertEquals(listOf("a", "b"), ShareTargetOrder.include(listOf("a"), "b"))
        assertEquals(listOf("a", "b"), ShareTargetOrder.include(listOf("a", "b"), "b"))
        assertEquals(listOf("a"), ShareTargetOrder.exclude(listOf("a", "b"), "b"))
    }

    @Test
    fun theChosenOrderIsAutomaticByDefaultSurvivesARestartAndResets() {
        val kv = MapKvStore()
        val first = BaseAppSettings(kv)
        assertNull(first.sharing.shareTargetOrder.value)
        first.sharing.setShareTargetOrder(listOf("fx-1", "legacy:2"))
        assertEquals(listOf("fx-1", "legacy:2"), BaseAppSettings(kv).sharing.shareTargetOrder.value)
        first.sharing.setShareTargetOrder(emptyList())
        assertEquals(emptyList<String>(), BaseAppSettings(kv).sharing.shareTargetOrder.value)
        first.sharing.setShareTargetOrder(null)
        assertNull(BaseAppSettings(kv).sharing.shareTargetOrder.value)
        first.sharing.setShareTargetOrder(listOf("fx-1"))
        first.resetToDefaults()
        assertNull(first.sharing.shareTargetOrder.value)
        assertNull(BaseAppSettings(kv).sharing.shareTargetOrder.value)
    }

    @Test
    fun anOrderSavedBeforeTheBoardCouldBeChosenGetsItOnceAtTheEnd() {
        val kv = MapKvStore()
        kv.putString("share_target_order", "fx-1\nfx-2")
        val upgraded = BaseAppSettings(kv)
        assertEquals(listOf("fx-1", "fx-2", ShareTargetOrder.BULLETIN_BOARD), upgraded.sharing.shareTargetOrder.value)
        upgraded.sharing.setShareTargetOrder(listOf("fx-1", "fx-2"))
        assertEquals(listOf("fx-1", "fx-2"), BaseAppSettings(kv).sharing.shareTargetOrder.value)
    }

    @Test
    fun anUpgradeKeepsAutomaticAsItIs() {
        assertNull(BaseAppSettings(MapKvStore()).sharing.shareTargetOrder.value)
    }
}
