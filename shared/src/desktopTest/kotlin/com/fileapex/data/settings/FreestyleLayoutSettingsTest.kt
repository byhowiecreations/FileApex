package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Freestyle layout settings promise, whoever owns the code that keeps them. */
class FreestyleLayoutSettingsTest {
    private val kv = MapKvStore()
    private fun settings() = BaseAppSettings(kv)
    private val modes = FreestyleLayoutMode.entries

    @Test
    fun optionsPositionIsKeptPerModeAndSurvivesARestart() {
        val first = settings()
        first.freestyle.setOptionsPosition(FreestyleLayoutMode.CARDS_HORIZONTAL, 1f, 2f)
        first.freestyle.setOptionsPosition(FreestyleLayoutMode.TILES, 3f, 4f)
        val second = settings()
        assertEquals(1f, second.freestyle.optionsPosX(FreestyleLayoutMode.CARDS_HORIZONTAL).value)
        assertEquals(2f, second.freestyle.optionsPosY(FreestyleLayoutMode.CARDS_HORIZONTAL).value)
        assertEquals(3f, second.freestyle.optionsPosX(FreestyleLayoutMode.TILES).value)
        assertEquals(4f, second.freestyle.optionsPosY(FreestyleLayoutMode.TILES).value)
        assertEquals(1f, second.freestyle.optionsPosX(FreestyleLayoutMode.CARDS_VERTICAL).value)
        first.freestyle.setOptionsPosition(FreestyleLayoutMode.TILES, null, null)
        assertNull(settings().freestyle.optionsPosX(FreestyleLayoutMode.TILES).value)
    }

    @Test
    fun nodeOffsetsAreKeptPerModeAndSurviveARestart() {
        val first = settings()
        first.freestyle.setNodeOffset(FreestyleLayoutMode.CARDS_HORIZONTAL, "fx-a", 1f, 2f)
        first.freestyle.setNodeOffset(FreestyleLayoutMode.CARDS_VERTICAL, "fx-a", 3f, 4f)
        first.freestyle.setNodeOffset(FreestyleLayoutMode.TILES, "fx-b", 5f, 6f)
        val second = settings()
        assertEquals(mapOf("fx-a" to (1f to 2f)), second.freestyle.nodeOffsets(FreestyleLayoutMode.CARDS_HORIZONTAL).value)
        assertEquals(mapOf("fx-a" to (3f to 4f)), second.freestyle.nodeOffsets(FreestyleLayoutMode.CARDS_VERTICAL).value)
        assertEquals(mapOf("fx-b" to (5f to 6f)), second.freestyle.nodeOffsets(FreestyleLayoutMode.TILES).value)
    }

    @Test
    fun menuOrdersAreKeptPerModeAndTheVerticalOnesFallBackToTheHorizontalOnes() {
        val first = settings()
        first.freestyle.setMenuOrder(FreestyleLayoutMode.CARDS_HORIZONTAL, "fx-a", "files,settings")
        first.freestyle.setMenuOrder(FreestyleLayoutMode.TILES, "fx-a", "settings")
        val second = settings()
        assertEquals(mapOf("fx-a" to "files,settings"), second.freestyle.menuOrders(FreestyleLayoutMode.CARDS_HORIZONTAL).value)
        assertEquals(mapOf("fx-a" to "files,settings"), second.freestyle.menuOrders(FreestyleLayoutMode.CARDS_VERTICAL).value)
        assertEquals(mapOf("fx-a" to "settings"), second.freestyle.menuOrders(FreestyleLayoutMode.TILES).value)
        first.freestyle.setMenuOrder(FreestyleLayoutMode.CARDS_VERTICAL, "fx-a", "files")
        assertEquals(mapOf("fx-a" to "files"), settings().freestyle.menuOrders(FreestyleLayoutMode.CARDS_VERTICAL).value)
    }

    @Test
    fun pinnedActionsAreAddedRemovedAndResetPerMode() {
        val first = settings()
        modes.forEach { first.freestyle.setPinnedActionOffset(it, "files", 1f, 2f) }
        first.freestyle.setPinnedActionOffset(FreestyleLayoutMode.TILES, "settings", 3f, 4f)
        val second = settings()
        assertEquals(mapOf("files" to (1f to 2f)), second.freestyle.pinnedActions(FreestyleLayoutMode.CARDS_HORIZONTAL).value)
        assertEquals(mapOf("files" to (1f to 2f)), second.freestyle.pinnedActions(FreestyleLayoutMode.CARDS_VERTICAL).value)
        assertEquals(mapOf("files" to (1f to 2f), "settings" to (3f to 4f)), second.freestyle.pinnedActions(FreestyleLayoutMode.TILES).value)
        first.freestyle.removePinnedAction(FreestyleLayoutMode.TILES, "files")
        assertEquals(mapOf("settings" to (3f to 4f)), settings().freestyle.pinnedActions(FreestyleLayoutMode.TILES).value)
        first.freestyle.resetPinnedActions(FreestyleLayoutMode.CARDS_HORIZONTAL)
        assertTrue(settings().freestyle.pinnedActions(FreestyleLayoutMode.CARDS_HORIZONTAL).value.isEmpty())
        assertEquals(mapOf("files" to (1f to 2f)), settings().freestyle.pinnedActions(FreestyleLayoutMode.CARDS_VERTICAL).value)
    }

    @Test
    fun theOldOffsetStringsAreNoLongerImported() {
        kv.putString("freestyle_card_node_offsets", "fx-a|9.0|8.0")
        kv.putString("freestyle_card_vert_node_offsets", "fx-a|7.0|6.0")
        kv.putString("freestyle_tile_node_offsets", "fx-b|5.0|4.0")
        val s = settings()
        assertTrue(s.freestyle.nodeOffsets(FreestyleLayoutMode.CARDS_HORIZONTAL).value.isEmpty())
        assertTrue(s.freestyle.nodeOffsets(FreestyleLayoutMode.CARDS_VERTICAL).value.isEmpty())
        assertTrue(s.freestyle.nodeOffsets(FreestyleLayoutMode.TILES).value.isEmpty())
    }

    @Test
    fun layoutModeTutorialAndOptionsOrderStartAtTheirDefaults() {
        val s = settings()
        assertEquals(FreestyleLayoutMode.DEFAULT, s.freestyle.layoutModeFlow.value)
        assertEquals(false, s.freestyle.editTutorialShownFlow.value)
        assertEquals("files,add_device,join_device,send_clipboard,check_batteries,settings", s.freestyle.optionsMenuOrderFlow.value)
        s.freestyle.setLayoutMode(FreestyleLayoutMode.TILES)
        s.freestyle.setEditTutorialShown(true)
        s.freestyle.setOptionsMenuOrder("settings,files")
        val again = settings()
        assertEquals(FreestyleLayoutMode.TILES, again.freestyle.layoutModeFlow.value)
        assertEquals(true, again.freestyle.editTutorialShownFlow.value)
        assertEquals("settings,files", again.freestyle.optionsMenuOrderFlow.value)
    }

    @Test
    fun resetToDefaultsForgetsEveryFreestyleChoice() {
        val s = settings()
        s.freestyle.setOptionsPosition(FreestyleLayoutMode.TILES, 1f, 2f)
        s.freestyle.setNodeOffset(FreestyleLayoutMode.TILES, "fx-a", 1f, 2f)
        s.freestyle.setMenuOrder(FreestyleLayoutMode.TILES, "fx-a", "files")
        s.freestyle.setPinnedActionOffset(FreestyleLayoutMode.TILES, "files", 1f, 2f)
        s.freestyle.setLayoutMode(FreestyleLayoutMode.TILES)
        s.resetToDefaults()
        assertNull(s.freestyle.optionsPosX(FreestyleLayoutMode.TILES).value)
        assertTrue(s.freestyle.nodeOffsets(FreestyleLayoutMode.TILES).value.isEmpty())
        assertTrue(s.freestyle.menuOrders(FreestyleLayoutMode.TILES).value.isEmpty())
        assertTrue(s.freestyle.pinnedActions(FreestyleLayoutMode.TILES).value.isEmpty())
        assertEquals(FreestyleLayoutMode.DEFAULT, s.freestyle.layoutModeFlow.value)
        val after = settings()
        assertNull(after.freestyle.optionsPosX(FreestyleLayoutMode.TILES).value)
        assertTrue(after.freestyle.nodeOffsets(FreestyleLayoutMode.TILES).value.isEmpty())
    }
}
