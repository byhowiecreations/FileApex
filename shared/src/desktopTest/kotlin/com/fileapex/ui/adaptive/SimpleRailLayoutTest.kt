package com.fileapex.ui.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleRailLayoutTest {

    private val heights = mapOf(
        SimpleRailEntry.Home to 100,
        SimpleRailEntry.LocalFiles to 100,
        SimpleRailEntry.Browse to 140,
        SimpleRailEntry.Settings to 100
    )
    private val more = 90

    @Test
    fun everythingStaysWhenThereIsRoom() {
        assertTrue(hiddenRailEntries(heights, more, available = 440).isEmpty())
    }

    @Test
    fun shortWindowKeepsHomeLocalAndSplitViewAndMovesSettingsToMore() {
        val hidden = hiddenRailEntries(heights, more, available = 430)
        assertEquals(setOf(SimpleRailEntry.Settings), hidden)
    }

    @Test
    fun tinyWindowStillLeavesAWayToReachEverything() {
        val hidden = hiddenRailEntries(heights, more, available = 50)
        assertEquals(heights.keys, hidden)
    }
}
